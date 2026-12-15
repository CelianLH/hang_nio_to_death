//! Opt-in Copernicus DEM GLO-30 surface sampling, not a surveyed road elevation.
//! https://copernicus-dem-30m.s3.amazonaws.com/readme.html
//! Call only after checking feature flags, consent and route datum. No route
//! coordinates, account credentials or client headers are forwarded to S3.
//! The provider sees the requested degree tiles and byte ranges within them.

use futures_util::{StreamExt, stream};
use reqwest::{
    Client, StatusCode,
    header::{self, HeaderValue},
    redirect::Policy,
};
use std::{
    collections::BTreeMap,
    io::{self, Cursor, Read, Seek, SeekFrom},
    sync::{Arc, LazyLock},
    time::Duration,
};
use tiff::{
    decoder::{Decoder, DecodingResult, Limits},
    tags::Tag,
};
use tokio::{sync::Semaphore, task::spawn_blocking, time::timeout};

const HEADER: usize = 16 * 1024;
const SIDE: usize = 1024;
const DECODED: usize = SIDE * SIDE * 4;
const MAX_COMPRESSED: usize = DECODED + 128 * 1024;
const MAX_POINTS: usize = 512;
const MAX_TILES: usize = 8;
const MAX_BLOCKS: usize = 24;
const MAX_BYTES: usize = 32 * 1024 * 1024;
const DEADLINE: Duration = Duration::from_secs(10);
// Acquire *before* downloading the compressed bytes. The worker keeps its
// permit until all image buffers drop, even if the requester goes away.
static SLOTS: Semaphore = Semaphore::const_new(2);
static CLIENT: LazyLock<Option<Client>> = LazyLock::new(|| {
    Client::builder()
        .https_only(true)
        .redirect(Policy::none())
        .connect_timeout(Duration::from_secs(4))
        .timeout(Duration::from_secs(7))
        .build()
        .ok()
});

#[derive(Clone, Copy, Debug, Eq, PartialEq, Ord, PartialOrd)]
struct Tile {
    south: i32,
    west: i32,
}

impl Tile {
    fn url(self) -> String {
        let ns = if self.south < 0 { 'S' } else { 'N' };
        let ew = if self.west < 0 { 'W' } else { 'E' };
        let name = format!(
            "Copernicus_DSM_COG_10_{ns}{:02}_00_{ew}{:03}_00_DEM",
            self.south.abs(),
            self.west.abs()
        );
        format!("https://copernicus-dem-30m.s3.amazonaws.com/{name}/{name}.tif")
    }

    // The documented longitudinal grid varies with latitude. Never infer
    // sampling scale from coordinates alone: verify it against the IFD below.
    fn width(self) -> usize {
        match self.south.max(-self.south - 1) {
            0..=49 => 3600,
            50..=59 => 2400,
            60..=69 => 1800,
            70..=79 => 1200,
            80..=84 => 720,
            _ => 360,
        }
    }
}

#[derive(Debug)]
struct Pixel {
    index: usize,
    x: usize,
    y: usize,
}

// PixelIsPoint: north/west centers included, east/south duplicates removed.
// Round on the global lattice *before* picking a tile, including at seams.
fn nearest(index: usize, (lat, lon): (f64, f64)) -> Option<(Tile, Pixel)> {
    if !(-90.0..=90.0).contains(&lat) || !(-180.0..=180.0).contains(&lon) {
        return None;
    }
    let row = ((90.0 - lat) * 3600.0).round() as usize;
    if row >= 180 * 3600 {
        return None;
    }
    let mut tile = Tile {
        south: 89 - (row / 3600) as i32,
        west: 0,
    };
    let width = tile.width();
    let col = ((lon + 180.0) * width as f64).round() as usize;
    tile.west = ((col / width) % 360) as i32 - 180;
    Some((
        tile,
        Pixel {
            index,
            x: col % width,
            y: row % 3600,
        },
    ))
}

struct Part {
    bytes: Vec<u8>,
    size: usize,
    etag: HeaderValue,
}

fn object_size(content_range: &str, start: usize, len: usize) -> Option<usize> {
    let end = start.checked_add(len)?.checked_sub(1)?;
    let (range, total) = content_range.split_once('/')?;
    let size = total.parse::<usize>().ok()?;
    (range == format!("bytes {start}-{end}")
        && size > end
        && len < size
        && size <= 128 * 1024 * 1024)
        .then_some(size)
}

async fn range(tile: Tile, start: usize, len: usize, previous: Option<&Part>) -> Option<Part> {
    if !(1..=MAX_COMPRESSED).contains(&len) {
        return None;
    }
    let end = start.checked_add(len)? - 1;
    let mut request = CLIENT
        .as_ref()?
        .get(tile.url())
        .header(header::RANGE, format!("bytes={start}-{end}"))
        .header(header::ACCEPT_ENCODING, "identity");
    if let Some(first) = previous {
        request = request.header(header::IF_MATCH, first.etag.clone());
    }
    let mut response = request.send().await.ok()?;
    if response.status() != StatusCode::PARTIAL_CONTENT
        || response.content_length() != Some(len as u64)
    {
        return None;
    }
    let headers = response.headers();
    if headers.contains_key(header::CONTENT_ENCODING) {
        return None;
    }
    let size = object_size(
        headers.get(header::CONTENT_RANGE)?.to_str().ok()?,
        start,
        len,
    )?;
    let etag = headers.get(header::ETAG)?.clone();
    let raw = etag.to_str().ok()?;
    if !raw.starts_with('"')
        || !raw.ends_with('"')
        || raw.len() > 128
        || previous.is_some_and(|p| size != p.size || etag != p.etag)
    {
        return None;
    }
    let mut bytes = Vec::with_capacity(len);
    while let Some(chunk) = response.chunk().await.ok()? {
        if chunk.len() > len - bytes.len() {
            return None;
        }
        bytes.extend_from_slice(&chunk);
    }
    (bytes.len() == len).then_some(Part { bytes, size, etag })
}

// Decoder::new reads the first IFD before with_limits can be applied. Admit
// only classic, small, little-endian metadata and cap tag counts *before*
// invoking the maintained TIFF parser. No image/strip data is decoded here.
fn bounded_ifd(data: &[u8]) -> Option<()> {
    if !data.starts_with(b"II*\0") || data.windows(16).any(|s| s == b"MASK_INTERLEAVED") {
        return None;
    }
    let offset = u32::from_le_bytes(data.get(4..8)?.try_into().ok()?) as usize;
    let ifd = data.get(offset..)?;
    let n = u16::from_le_bytes(ifd.get(..2)?.try_into().ok()?) as usize;
    if n > 64 {
        return None;
    }
    let mut previous = 0;
    for entry in ifd.get(2..2 + n * 12)?.chunks_exact(12) {
        let id = u16::from_le_bytes(entry[..2].try_into().ok()?);
        let count = u32::from_le_bytes(entry[4..8].try_into().ok()?);
        if id <= previous || count > 512 {
            return None;
        }
        previous = id;
    }
    Some(())
}

fn valid_geo(keys: &[u16]) -> bool {
    if keys.len() < 4 || keys[..3] != [1, 1, 0] || keys.len() != 4 + keys[3] as usize * 4 {
        return false;
    }
    let mut required = 0;
    let mut previous = 0;
    for k in keys[4..].chunks_exact(4) {
        if k[0] <= previous {
            return false;
        }
        previous = k[0];
        match k {
            [1024, 0, 1, 2] => required |= 1, // geographic
            [1025, 0, 1, 2] => required |= 2, // PixelIsPoint
            [2048, 0, 1, 4326] => required |= 4,
            [2054, 0, 1, 9102] => required |= 8, // degrees
            [2049, 34737, _, _] | [2057 | 2059, 34736, 1, _] => (),
            _ => return false,
        }
    }
    required == 15
}

struct Block {
    tile: Tile,
    header: Arc<Part>,
    chunk: usize,
    start: usize,
    len: usize,
    nodata: Option<f32>,
    pixels: Vec<Pixel>,
}

fn metadata(tile: Tile, header: Part, points: Vec<Pixel>) -> Option<Vec<Block>> {
    bounded_ifd(&header.bytes)?;
    let mut decoder = Decoder::new(Cursor::new(&header.bytes)).ok()?;
    let width = tile.width();
    if decoder.dimensions().ok()? != (width as u32, 3600)
        || decoder.chunk_dimensions() != (SIDE as u32, SIDE as u32)
    {
        return None;
    }
    for (tag, expected) in [
        (Tag::BitsPerSample, 32),
        (Tag::Compression, 8),
        (Tag::PhotometricInterpretation, 1),
        (Tag::SamplesPerPixel, 1),
        (Tag::PlanarConfiguration, 1),
        (Tag::Predictor, 3),
        (Tag::SampleFormat, 3),
    ] {
        if decoder.get_tag_u32(tag).ok()? != expected {
            return None;
        }
    }
    if decoder
        .find_tag_unsigned::<u32>(Tag::Orientation)
        .ok()?
        .unwrap_or(1)
        != 1
        || decoder
            .find_tag_unsigned::<u32>(Tag::NewSubfileType)
            .ok()?
            .unwrap_or(0)
            != 0
        || [
            Tag::ModelTransformationTag,
            Tag::SubIfd,
            Tag::ExtraSamples,
            Tag::SubfileType,
        ]
        .iter()
        .any(|&tag| !matches!(decoder.find_tag(tag), Ok(None)))
        || !valid_geo(&decoder.get_tag_u16_vec(Tag::GeoKeyDirectoryTag).ok()?)
    {
        return None;
    }
    let scale = decoder.get_tag_f64_vec(Tag::ModelPixelScaleTag).ok()?;
    let tie = decoder.get_tag_f64_vec(Tag::ModelTiepointTag).ok()?;
    if scale.len() != 3
        || !scale.iter().all(|n| n.is_finite())
        || (scale[0] * width as f64 - 1.0).abs() > 1e-9
        || (scale[1] * 3600.0 - 1.0).abs() > 1e-9
        || scale[2] != 0.0
        || tie
            != [
                0.0,
                0.0,
                0.0,
                tile.west as f64,
                (tile.south + 1) as f64,
                0.0,
            ]
    {
        return None;
    }
    let nodata = match decoder.find_tag(Tag::GdalNodata).ok()? {
        None => None,
        Some(value) => Some(value.into_string().ok()?.trim().parse::<f32>().ok()?),
    };
    let offsets = decoder.get_tag_u32_vec(Tag::TileOffsets).ok()?;
    let counts = decoder.get_tag_u32_vec(Tag::TileByteCounts).ok()?;
    let columns = width.div_ceil(SIDE);
    if offsets.len() != columns * 3600_usize.div_ceil(SIDE) || counts.len() != offsets.len() {
        return None;
    }
    let mut groups = BTreeMap::new();
    for p in points {
        let chunk = (p.y / SIDE) * columns + p.x / SIDE;
        groups.entry(chunk).or_insert_with(Vec::new).push(p);
    }
    let header = Arc::new(header);
    Some(
        groups
            .into_iter()
            .filter_map(|(chunk, pixels)| {
                let start = *offsets.get(chunk)? as usize;
                let len = *counts.get(chunk)? as usize;
                if start < HEADER
                    || !(1..=MAX_COMPRESSED).contains(&len)
                    || start.checked_add(len)? > header.size
                {
                    return None;
                }
                Some(Block {
                    tile,
                    header: header.clone(),
                    chunk,
                    start,
                    len,
                    nodata,
                    pixels,
                })
            })
            .collect(),
    )
}

// Present two in-memory ranges to tiff. No implicit seeks to the network,
// filling in gaps with zeros, complete file allocations, or temporary files.
struct Sparse<'a> {
    header: &'a [u8],
    start: usize,
    bytes: &'a [u8],
    pos: usize,
}

impl Read for Sparse<'_> {
    fn read(&mut self, dst: &mut [u8]) -> io::Result<usize> {
        let src = if self.pos >= self.start {
            self.bytes.get(self.pos - self.start..)
        } else {
            self.header.get(self.pos..)
        }
        .ok_or(io::ErrorKind::UnexpectedEof)?;
        let n = src.len().min(dst.len());
        dst[..n].copy_from_slice(&src[..n]);
        self.pos += n;
        Ok(n)
    }
}

impl Seek for Sparse<'_> {
    fn seek(&mut self, from: SeekFrom) -> io::Result<u64> {
        self.pos = match from {
            SeekFrom::Start(n) => usize::try_from(n).ok(),
            SeekFrom::Current(n) => isize::try_from(n)
                .ok()
                .and_then(|n| self.pos.checked_add_signed(n)),
            SeekFrom::End(_) => None,
        }
        .ok_or(io::ErrorKind::InvalidInput)?;
        Ok(self.pos as u64)
    }
}

fn height(value: f32, nodata: Option<f32>) -> Option<f64> {
    (value.is_finite() && (-500.0..=9000.0).contains(&value) && Some(value) != nodata)
        .then_some(value as f64)
}

fn decode(job: Block, bytes: Vec<u8>) -> Option<Vec<(usize, f64)>> {
    let mut limits = Limits::default();
    limits.decoding_buffer_size = DECODED;
    limits.intermediate_buffer_size = MAX_COMPRESSED;
    limits.ifd_value_size = HEADER;
    let source = Sparse {
        header: &job.header.bytes,
        start: job.start,
        bytes: &bytes,
        pos: 0,
    };
    let mut decoder = Decoder::new(source).ok()?.with_limits(limits);
    let chunk = job.chunk as u32;
    // The final blocks of a tile have a smaller output stride (padding removed).
    let (w, h) = decoder.chunk_data_dimensions(chunk);
    let DecodingResult::F32(values) = decoder.read_chunk(chunk).ok()? else {
        return None;
    };
    if values.len() != (w * h) as usize {
        return None;
    }
    Some(
        job.pixels
            .into_iter()
            .filter_map(|p| {
                let offset = (p.y % SIDE) * w as usize + p.x % SIDE;
                Some((p.index, height(*values.get(offset)?, job.nodata)?))
            })
            .collect(),
    )
}

async fn blocks((tile, points): (Tile, Vec<Pixel>)) -> Vec<Block> {
    let Ok(permit) = SLOTS.acquire().await else {
        return vec![];
    };
    let Some(header) = range(tile, 0, HEADER, None).await else {
        return vec![];
    };
    spawn_blocking(move || {
        let _permit = permit;
        metadata(tile, header, points).unwrap_or_default()
    })
    .await
    .unwrap_or_default()
}

async fn sample(job: Block) -> Option<Vec<(usize, f64)>> {
    let permit = SLOTS.acquire().await.ok()?;
    let part = range(job.tile, job.start, job.len, Some(&job.header)).await?;
    spawn_blocking(move || {
        let _permit = permit;
        decode(job, part.bytes)
    })
    .await
    .ok()?
}

/// WGS84 (latitude, longitude) in, one optional DSM height in metres per
/// point out. A missing tile, budget exhaustion or timeout is not sea level.
pub async fn elevations(points: &[(f64, f64)]) -> Vec<Option<f64>> {
    let mut result = vec![None; points.len()];
    if points.len() > MAX_POINTS {
        return result;
    }
    let mut grouped = BTreeMap::new();
    for (i, &point) in points.iter().enumerate() {
        if let Some((tile, pixel)) = nearest(i, point) {
            grouped.entry(tile).or_insert_with(Vec::new).push(pixel);
        }
    }
    let mut remaining = MAX_BYTES - HEADER * MAX_TILES;
    let mut work = stream::iter(grouped.into_iter().take(MAX_TILES))
        .map(blocks)
        .buffer_unordered(2)
        .flat_map(stream::iter)
        .filter(|job| {
            let allowed = job.len <= remaining;
            if allowed {
                remaining -= job.len;
            }
            std::future::ready(allowed)
        })
        .take(MAX_BLOCKS)
        .map(sample)
        .buffer_unordered(2);
    let _ = timeout(DEADLINE, async {
        while let Some(batch) = work.next().await {
            for (i, value) in batch.into_iter().flatten() {
                result[i] = Some(value);
            }
        }
    })
    .await;
    result
}

#[cfg(test)]
mod tests {
    use super::*;
    use tiff::encoder::{
        TiffEncoder,
        compression::{CompressionAlgorithm, Deflate},
    };

    #[test]
    fn nearest_honours_deleted_east_south_edges_and_wrap() {
        let (tile, pixel) = nearest(0, (39.00001, 116.99999)).unwrap();
        assert_eq!((tile.south, tile.west, pixel.x, pixel.y), (38, 117, 0, 0));
        let (tile, pixel) = nearest(0, (-54.5, 180.0)).unwrap();
        assert_eq!(
            (tile.south, tile.west, pixel.x, pixel.y, tile.width()),
            (-55, -180, 0, 1800, 2400)
        );
        assert!(
            tile.url()
                .ends_with("/Copernicus_DSM_COG_10_S55_00_W180_00_DEM.tif")
        );
        assert!(nearest(0, (f64::NAN, 0.0)).is_none());
        assert!(nearest(0, (0.0, 180.01)).is_none());
        assert!(nearest(0, (-90.0, 0.0)).is_none());
    }

    #[test]
    fn reject_inexact_ranges_unbounded_directories_and_bad_crs() {
        assert_eq!(object_size("bytes 16-19/35", 16, 4), Some(35));
        for bad in [
            "bytes 16-19/*",
            "bytes 16-19/19",
            "bytes 15-18/35",
            "bytes 16-19/900000000",
        ] {
            assert_eq!(object_size(bad, 16, 4), None);
        }
        assert_eq!(object_size("bytes 0-15/16", 0, 16), None);
        assert!(bounded_ifd(b"II*\0\x08\0\0\0\xff\xff").is_none());
        assert!(
            bounded_ifd(b"II*\0\x08\0\0\0\x01\0\x00\x01\x03\0\xff\xff\xff\xff\0\0\0\0").is_none()
        );
        let mut keys = KEYS;
        keys[15] = 3857;
        assert!(!valid_geo(&keys));
        keys = KEYS;
        keys[11] = 1;
        assert!(!valid_geo(&keys)); // PixelIsArea requires different tiepoint semantics
        assert!(!valid_geo(&KEYS[..19]));
    }

    const KEYS: [u16; 20] = [
        1, 1, 0, 4, 1024, 0, 1, 2, 1025, 0, 1, 2, 2048, 0, 1, 4326, 2054, 0, 1, 9102,
    ];
    const TILE: Tile = Tile {
        south: 39,
        west: 116,
    };

    fn fixture(len: usize, predictor: u16) -> Part {
        let mut stream = Cursor::new(Vec::new());
        {
            let mut file = TiffEncoder::new(&mut stream).unwrap();
            let mut d = file.image_directory().unwrap();
            for (tag, value) in [
                (Tag::ImageWidth, 3600u16),
                (Tag::ImageLength, 3600),
                (Tag::BitsPerSample, 32),
                (Tag::Compression, 8),
                (Tag::PhotometricInterpretation, 1),
                (Tag::SamplesPerPixel, 1),
                (Tag::PlanarConfiguration, 1),
                (Tag::Predictor, predictor),
                (Tag::TileWidth, 1024),
                (Tag::TileLength, 1024),
                (Tag::SampleFormat, 3),
            ] {
                d.write_tag(tag, value).unwrap();
            }
            let offsets = (0..16)
                .map(|n| (HEADER + n * len) as u32)
                .collect::<Vec<_>>();
            d.write_tag(Tag::TileOffsets, &offsets[..]).unwrap();
            d.write_tag(Tag::TileByteCounts, &[len as u32; 16][..])
                .unwrap();
            d.write_tag(Tag::ModelPixelScaleTag, &[1. / 3600., 1. / 3600., 0.][..])
                .unwrap();
            d.write_tag(Tag::ModelTiepointTag, &[0., 0., 0., 116., 40., 0.][..])
                .unwrap();
            d.write_tag(Tag::GeoKeyDirectoryTag, &KEYS[..]).unwrap();
            d.write_tag(Tag::GdalNodata, "-9999").unwrap();
            d.finish().unwrap();
        }
        let mut bytes = stream.into_inner();
        bytes.resize(HEADER, 0);
        Part {
            bytes,
            size: HEADER + 16 * len,
            etag: HeaderValue::from_static("\"fixture\""),
        }
    }

    #[test]
    fn reject_masked_or_misplaced_tile_unsupported_predictor_and_oversize_block() {
        let mut masked = fixture(100, 3);
        masked.bytes[4000..4016].copy_from_slice(b"MASK_INTERLEAVED");
        assert!(metadata(TILE, masked, vec![]).is_none());
        assert!(metadata(Tile { west: 115, ..TILE }, fixture(100, 3), vec![]).is_none());
        assert!(metadata(TILE, fixture(100, 1), vec![]).is_none());
        let pixel = Pixel {
            index: 1,
            x: 0,
            y: 0,
        };
        assert!(
            metadata(TILE, fixture(MAX_COMPRESSED + 1, 3), vec![pixel])
                .unwrap()
                .is_empty()
        );
    }

    #[test]
    fn float_predictor_real_block_layout_masks_nodata_and_preserves_indices() {
        // A padded edge tile: the second row is *not* 1024 samples wide after decoding.
        let mut raw = vec![0u8; DECODED];
        let row = &mut raw[4 * SIDE..8 * SIDE];
        for (x, value) in [42.25_f32, -9999., f32::NAN, 0., -15.]
            .into_iter()
            .enumerate()
        {
            for (plane, b) in value.to_be_bytes().into_iter().enumerate() {
                row[plane * SIDE + x] = b;
            }
        }
        for i in (1..row.len()).rev() {
            row[i] = row[i].wrapping_sub(row[i - 1]);
        }
        let mut bytes = vec![];
        Deflate::default().write_to(&mut bytes, &raw).unwrap();
        let points = [1, 3, 0, 4, 2, 0]
            .into_iter()
            .enumerate()
            .map(|(index, x)| Pixel {
                index,
                x: 3072 + x,
                y: 3073,
            })
            .collect();
        let mut jobs = metadata(TILE, fixture(bytes.len(), 3), points).unwrap();
        assert_eq!(jobs.len(), 1);
        let job = jobs.pop().unwrap();
        assert_eq!(job.chunk, 15);
        assert_eq!(
            decode(job, bytes).unwrap(),
            vec![(1, 0.), (2, 42.25), (3, -15.), (5, 42.25)]
        );
    }

    #[tokio::test]
    async fn invalid_and_oversized_batches_are_missing_not_zero() {
        assert_eq!(
            elevations(&[(180., 0.), (f64::NAN, 0.)]).await,
            vec![None; 2]
        );
        assert_eq!(
            elevations(&[(1., 2.); MAX_POINTS + 1]).await,
            vec![None; MAX_POINTS + 1]
        );
    }

    /// Explicit public controls only. No vehicle, route, API credentials or user coordinates.
    #[tokio::test]
    #[ignore = "live public S3 range requests; run manually"]
    async fn public_glo30_n39e116_matches_reference() {
        let values = elevations(&[(39.984154, 116.307490), (39.904989, 116.405285)]).await;
        for (v, expected) in values.into_iter().zip([50.18, 46.40]) {
            assert!((v.unwrap() - expected).abs() < 0.01);
        }
    }
}
