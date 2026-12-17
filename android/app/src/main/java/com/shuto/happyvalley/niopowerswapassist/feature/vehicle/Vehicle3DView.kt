package com.shuto.happyvalley.niopowerswapassist.feature.vehicle

import android.annotation.SuppressLint
import android.util.Base64
import android.webkit.WebView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

data class Vehicle3DState(
    val doorFrontLeft: Boolean = false,
    val doorFrontRight: Boolean = false,
    val doorRearLeft: Boolean = false,
    val doorRearRight: Boolean = false,
    val windowFrontLeft: Boolean = false,
    val windowFrontRight: Boolean = false,
    val windowRearLeft: Boolean = false,
    val windowRearRight: Boolean = false,
    val trunk: Boolean = false,
    val frunk: Boolean = false,
)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun Vehicle3DView(
    glb: ByteArray,
    state: Vehicle3DState,
    modifier: Modifier = Modifier,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val modelUrl = remember(glb) {
        "data:model/gltf-binary;base64," + Base64.encodeToString(glb, Base64.NO_WRAP)
    }
    val webView = remember(context) { WebView(context) }
    DisposableEffect(Unit) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }
    AndroidView(
        modifier = modifier,
        factory = {
            webView.apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = true
                settings.mediaPlaybackRequiresUserGesture = false
                setBackgroundColor(android.graphics.Color.BLACK)
                webViewClient = object : android.webkit.WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        android.util.Log.i("NioCar3D", "webview finished: $url")
                    }
                }
                webChromeClient = object : android.webkit.WebChromeClient() {
                    override fun onConsoleMessage(msg: android.webkit.ConsoleMessage?): Boolean {
                        android.util.Log.i("NioCar3D", "console ${msg?.messageLevel()} ${msg?.message()}")
                        return true
                    }
                }
                loadDataWithBaseURL(
                    "file:///android_asset/three/",
                    buildHtml(modelUrl),
                    "text/html",
                    "UTF-8",
                    null,
                )
            }
        },
        update = { view ->
            if (view.tag != modelUrl) {
                view.tag = modelUrl
                view.loadDataWithBaseURL(
                    "file:///android_asset/three/",
                    buildHtml(modelUrl),
                    "text/html",
                    "UTF-8",
                    null,
                )
            }
        },
    )
    LaunchedEffect(state) {
        webView.evaluateJavascript("window.setVehicleState(${stateJson(state)})", null)
    }
}

private fun stateJson(s: Vehicle3DState): String = buildString {
    append('{')
    append("\"doorLF\":${s.doorFrontLeft},")
    append("\"doorRF\":${s.doorFrontRight},")
    append("\"doorLB\":${s.doorRearLeft},")
    append("\"doorRB\":${s.doorRearRight},")
    append("\"winLF\":${s.windowFrontLeft},")
    append("\"winRF\":${s.windowFrontRight},")
    append("\"winLB\":${s.windowRearLeft},")
    append("\"winRB\":${s.windowRearRight},")
    append("\"trunk\":${s.trunk},")
    append("\"frunk\":${s.frunk}")
    append('}')
}

private fun buildHtml(modelUrl: String): String = """
<!doctype html><html><head>
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<style>html,body{margin:0;height:100%;overflow:hidden;background:radial-gradient(circle at 50% 40%,#263243,#090d14)}#hint{position:absolute;left:12px;bottom:10px;color:#9fb0c6;font:12px sans-serif;opacity:.7}</style>
</head><body><canvas id="out" style="position:fixed;inset:0;width:100%;height:100%;z-index:0"></canvas><div id="hint">拖动旋转 · 双指缩放</div><div id="status" style="position:absolute;left:12px;top:10px;color:#cfe2ff;font:13px sans-serif">初始化…</div>
<script src="three.min.js"></script><script src="GLTFLoader.js"></script><script src="OrbitControls.js"></script>
<script>
window.onerror=(m,s,l,c,e)=>{ console.log('JSERR '+m+' '+s+':'+l); document.body.innerHTML='<div style="color:#f88;padding:24px;font:14px sans-serif">3D 错误: '+m+'</div>'; };
const state={doorLF:false,doorRF:false,doorLB:false,doorRB:false,winLF:false,winRF:false,winLB:false,winRB:false,trunk:false,frunk:false};
const targets={}; let scene,camera,renderer,controls,car,clock;
function setStatus(t){ const e=document.getElementById('status'); if(e)e.textContent=t; console.log('STATUS '+t); }
function init(){ setStatus('创建场景');
 scene=new THREE.Scene(); scene.background=new THREE.Color(0x0b111a);
 camera=new THREE.PerspectiveCamera(32,innerWidth/innerHeight,.01,2000);
 renderer=new THREE.WebGLRenderer({antialias:false,alpha:false,preserveDrawingBuffer:true}); renderer.setPixelRatio(1); renderer.setSize(innerWidth,innerHeight); renderer.outputEncoding=THREE.sRGBEncoding; renderer.domElement.style.display='none'; document.body.appendChild(renderer.domElement); window.out=document.getElementById('out'); window.ctx=out.getContext('2d'); out.width=innerWidth; out.height=innerHeight; setStatus('渲染器 '+renderer.domElement.width+'x'+renderer.domElement.height+' WebGL='+renderer.getContext().getParameter(renderer.getContext().VERSION));
 controls=new THREE.OrbitControls(camera,renderer.domElement); controls.enableDamping=true; controls.dampingFactor=.08; controls.minDistance=.8; controls.maxDistance=18;
 scene.add(new THREE.HemisphereLight(0xcfe2ff,0x0b111a,2.0)); const d=new THREE.DirectionalLight(0xffffff,3); d.position.set(5,8,6); scene.add(d);
 const rim=new THREE.DirectionalLight(0x7fb6ff,1.8); rim.position.set(-5,3,-6); scene.add(rim);
 const ground=new THREE.Mesh(new THREE.CircleGeometry(20,64),new THREE.MeshStandardMaterial({color:0x151d28,roughness:.95,metalness:0})); ground.rotation.x=-Math.PI/2; ground.position.y=-0.02; scene.add(ground);
 
 clock=new THREE.Clock();
 setStatus('读取模型 '+MODEL_URL);
 new THREE.GLTFLoader().load(MODEL_URL,g=>{ car=g.scene; scene.add(car); car.traverse(o=>{ if(o.isMesh){
        o.visible=!/wall|floor|shadow|collision|parkline|\bfx\b|\bair\b|pplane|swap|rack|update_plane|car_cube|sun|cloud|double.?dash/i.test(o.name);
        if(!o.visible) return;
        const n=o.name.toLowerCase();
        let color=0x9aa3ad, metal=0.45, rough=0.35, opacity=1, transparent=false;
        if(n.includes('glass')||n.includes('skylight')){ color=0x223344; metal=0.1; rough=0.12; opacity=0.35; transparent=true; }
        else if(n.includes('wheel')||n.includes('tyre')||n.includes('tire')){ color=0x16181c; metal=0.1; rough=0.8; }
        else if(n.includes('light')||n.includes('lamp')){ color=0xffffff; metal=0.2; rough=0.2; }
        else if(n.includes('chrome')||n.includes('metal')){ color=0xcfd6df; metal=0.9; rough=0.2; }
        else if(n.includes('leather')||n.includes('cloth')||n.includes('carpet')){ color=0x252a30; metal=0.0; rough=0.9; }
        o.material=new THREE.MeshStandardMaterial({color:color,metalness:metal,roughness:rough,transparent:transparent,opacity:opacity,side:THREE.DoubleSide});
      } }); fit(); collect(car); setStatus('已加载'); },undefined,e=>{ setStatus('加载失败 '+e); document.body.innerHTML='<div style="color:#f88;padding:24px;font:14px sans-serif">车模加载失败</div>'; });
 animate();
}
function collect(root){ root.traverse(o=>{ o.userData.base=o.rotation.clone(); o.userData.basePos=o.position.clone(); }); }
function fit(){ car.updateMatrixWorld(true); const box=new THREE.Box3(); car.traverse(o=>{ if(o.isMesh && o.visible && o.geometry){ o.geometry.computeBoundingBox(); if(o.geometry.boundingBox) box.union(o.geometry.boundingBox.clone().applyMatrix4(o.matrixWorld)); } }); if(box.isEmpty()){ setStatus('无可见 Mesh'); return; } const s=box.getSize(new THREE.Vector3()); const c=box.getCenter(new THREE.Vector3()); const r=Math.max(s.x,s.y,s.z); camera.position.set(c.x+r*1.1,c.y+r*.55,c.z+r*1.35); controls.target.copy(c); camera.near=Math.max(r/100,.001); camera.far=r*20; camera.updateProjectionMatrix(); controls.update(); renderer.render(scene,camera); const gl=renderer.getContext(); document.getElementById('status').style.display='none'; }
function find(name){ let out=[]; car.traverse(o=>{ if(o.name===name||o.name.indexOf(name)===0) out.push(o); }); return out; }
function set(name,value,axis,amount){ find(name).forEach(o=>{ if(!targets[o.uuid]) targets[o.uuid]={r:o.rotation.clone(),p:o.position.clone(),v:0}; targets[o.uuid].v=value?amount:0; targets[o.uuid].axis=axis; }); }
window.setVehicleState=function(s){ Object.assign(state,s); set('Door_LF',s.doorLF,'y',1.1); set('Door_RF',s.doorRF,'y',-1.1); set('Door_LB',s.doorLB,'y',1.1); set('Door_RB',s.doorRB,'y',-1.1); set('Ctrl_Door_LF',s.doorLF,'y',1.1); set('Ctrl_Door_RF',s.doorRF,'y',-1.1); set('Ctrl_Door_LB',s.doorLB,'y',1.1); set('Ctrl_Door_RB',s.doorRB,'y',-1.1); set('DoorGlass_LF',s.winLF,'x',-0.5); set('DoorGlass_RF',s.winRF,'x',-0.5); set('DoorGlass_LB',s.winLB,'x',-0.5); set('DoorGlass_RB',s.winRB,'x',-0.5); set('Ctrl_Trunk',s.trunk,'x',-.8); set('Trunk',s.trunk,'x',-.8); set('Ctrl_Frunk',s.frunk,'x',.7); set('Hood',s.frunk,'x',.7); };
function animate(){ requestAnimationFrame(animate); const dt=Math.min(clock.getDelta(),.04); for(const k in targets){ const t=targets[k]; const o=car.getObjectByProperty('uuid',k); if(!o)continue; const v=t.v; o.rotation[t.axis]=THREE.MathUtils.lerp(o.rotation[t.axis], t.r[t.axis]+v, Math.min(1,dt*7)); } controls.update(); renderer.render(scene,camera); if(window.ctx){ ctx.drawImage(renderer.domElement,0,0,out.width,out.height); } }
addEventListener('resize',()=>{ if(!renderer)return; camera.aspect=innerWidth/innerHeight; camera.updateProjectionMatrix(); renderer.setSize(innerWidth,innerHeight); });
const MODEL_URL="$modelUrl"; init();
</script></body></html>
"""
