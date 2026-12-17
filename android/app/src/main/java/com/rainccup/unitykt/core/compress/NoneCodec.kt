package com.rainccup.unitykt.core.compress

class NoneCodec : CompressionCodec {

    override val type = CompressionType.None

    override fun decompress(input: ByteArray, expectedSize: Int): ByteArray = input

    override fun compress(input: ByteArray): ByteArray = input
}
