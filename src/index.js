import { createBrowserUseSession, connectBrowserUseSession, stopBrowserUseSession, streamBrowserUseRecording } from "./browser-use.js";
const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Authorization, Content-Type",
};

function json(data, status = 200, extra = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "Content-Type": "application/json; charset=utf-8", ...extra },
  });
}

const dashboard = String.raw`<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="theme-color" content="#101010"><meta name="description" content="Snapshots by Christo Way — capture website screenshots, split pages and record walkthroughs."><meta name="application-name" content="Snapshots"><meta name="apple-mobile-web-app-capable" content="yes"><meta name="apple-mobile-web-app-status-bar-style" content="black-translucent"><meta name="apple-mobile-web-app-title" content="Snapshots"><meta name="mobile-web-app-capable" content="yes"><meta property="og:type" content="website"><meta property="og:site_name" content="Snapshots by Christo Way"><meta property="og:title" content="Snapshots — Website Capture Studio"><meta property="og:description" content="Capture website screenshots, split long pages into separate images and record walkthrough videos."><meta property="og:url" content="https://snapshots.ericemamuzo.workers.dev/"><meta property="og:image" content="https://snapshots.ericemamuzo.workers.dev/brand/snapshots-icon-512.png"><meta property="og:image:secure_url" content="https://snapshots.ericemamuzo.workers.dev/brand/snapshots-icon-512.png"><meta property="og:image:type" content="image/png"><meta property="og:image:width" content="512"><meta property="og:image:height" content="512"><meta name="twitter:card" content="summary"><meta name="twitter:title" content="Snapshots — Website Capture Studio"><meta name="twitter:description" content="Capture website screenshots, split long pages into separate images and record walkthrough videos."><meta name="twitter:image" content="https://snapshots.ericemamuzo.workers.dev/brand/snapshots-icon-512.png"><link rel="manifest" href="/manifest.webmanifest"><link rel="icon" href="/brand/snapshots-icon-192.png" sizes="192x192" type="image/png"><link rel="icon" href="/brand/snapshots-icon-512.png" sizes="512x512" type="image/png"><link rel="apple-touch-icon" href="/brand/snapshots-icon-192.png" sizes="192x192"><title>Snapshots — by Christo Way</title>
<style>
*{box-sizing:border-box}body{margin:0;background:#fff;color:#171717;font:15px/1.5 system-ui,-apple-system,Segoe UI,sans-serif}a{color:inherit}button{touch-action:manipulation}
.intro{min-height:100svh;display:flex;flex-direction:column}.intro-wrap{width:min(1040px,100%);margin:0 auto;padding:22px 22px 54px}.topbar{display:flex;align-items:center;justify-content:space-between;gap:16px}.brand-lockup{display:flex;align-items:center;gap:12px}.brand-lockup img{width:112px;height:auto;max-height:42px;object-fit:contain}.brand-name{font-weight:750;letter-spacing:-.6px}.brand-name small{display:block;color:#777;font-size:11px;font-weight:500;letter-spacing:.12em;text-transform:uppercase}.top-actions{display:flex;align-items:center;gap:14px}.private-label{font-size:12px;color:#777}.menu-toggle{width:42px;height:42px;border:1px solid #e3e0d8;border-radius:8px;background:#fff;display:flex;flex-direction:column;justify-content:center;align-items:center;gap:6px;cursor:pointer;padding:0}.menu-toggle span{display:block;width:19px;height:2px;background:#171717;border-radius:2px}.site-menu{position:fixed;z-index:30;top:72px;right:max(18px,calc((100vw - 1040px)/2 + 22px));width:min(260px,calc(100vw - 36px));padding:10px;background:#fff;border:1px solid #e7e4dc;border-radius:10px;box-shadow:0 14px 38px #0002;display:none}.site-menu.open{display:block}.site-menu a{display:block;padding:13px 12px;text-decoration:none;font-size:14px;border-radius:6px}.site-menu a:hover,.site-menu a:focus{background:#f7f6f2;outline:none}@media(max-width:520px){.site-menu{top:66px;right:18px}}.capture-intro{margin-bottom:22px;padding:4px 0 18px;border-bottom:1px solid #eee}.capture-kicker{font-size:11px;font-weight:700;letter-spacing:.14em;text-transform:uppercase;color:#9a7832}.capture-intro h1{margin:7px 0 6px;font-size:29px}.capture-intro p{margin:0;color:#6b6b6b;max-width:570px;line-height:1.65}.capture-steps{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;margin-top:17px}.capture-step{padding:12px 13px;background:#faf9f6;border:1px solid #eeeae0;border-radius:8px}.capture-step b{display:block;font-size:12px;color:#292929}.capture-step span{display:block;margin-top:3px;color:#777;font-size:11px}@media(max-width:520px){.top-actions{gap:8px}.private-label{font-size:10px}.capture-steps{grid-template-columns:1fr;gap:7px}.capture-step{padding:9px 11px}.capture-intro h1{font-size:25px}}.gold-line{height:3px;width:42px;background:#b99745;margin:25px 0}.hero{display:grid;grid-template-columns:1fr 1fr;gap:36px;align-items:center;padding:50px 0 40px}.hero h1{font-size:clamp(36px,6vw,62px);line-height:1.02;letter-spacing:-2.5px;margin:0 0 18px;max-width:570px}.hero p{color:#656565;max-width:480px;font-size:16px;line-height:1.7}.hero-media{min-height:250px;display:flex;align-items:center;justify-content:center}.hero-media img{width:100%;height:auto;max-height:360px;object-fit:contain}.gold-button{display:inline-flex;align-items:center;justify-content:center;min-height:48px;padding:0 23px;border:0;border-radius:7px;background:#b99745;color:#111;font:650 14px system-ui;cursor:pointer;text-decoration:none;margin-top:16px}.private-note{margin-top:24px;padding:15px 17px;border-left:3px solid #b99745;background:#f7f6f2;color:#555;font-size:13px}.intro-links{display:flex;gap:20px;flex-wrap:wrap;margin-top:28px;font-size:13px}.intro-links a{text-decoration:none;border-bottom:1px solid #c8b47e;padding-bottom:3px}.made-by{margin-top:auto;padding:20px 22px;border-top:1px solid #eee;text-align:center;color:#777;font-size:12px}.made-by img{height:18px;width:auto;vertical-align:middle;margin:0 5px}.info-page{display:none;width:min(760px,100%);margin:38px auto;padding:0 20px 50px}.info-page h1{font-size:34px;letter-spacing:-1.2px}.info-page h2{font-size:17px;margin:25px 0 5px}.info-page p{color:#666;line-height:1.7}.back-link{border:0;background:none;text-decoration:underline;padding:0;font:inherit;cursor:pointer;color:#555}.app-shell{width:min(760px,100%);margin:0 auto;padding:24px 20px 60px}.app-shell header{border-bottom:2px solid #b99745;padding-bottom:18px}.app-shell .brand{display:flex;align-items:center;gap:10px}.app-shell .brand:before{content:none}.app-shell .panel{box-shadow:0 10px 35px #1110;border-radius:12px}.app-shell h1{letter-spacing:-.8px}.app-shell .primary{background:#171717;border-radius:7px}.app-shell .preset.active{background:#b99745;color:#111;border-color:#b99745}.app-shell .secondary{border-radius:7px}
@media(max-width:700px){.intro-wrap{padding:18px 18px 34px}.hero{grid-template-columns:1fr;gap:12px;padding:42px 0 20px}.hero-media{min-height:130px;order:-1}.hero-media img{max-height:190px}.hero h1{font-size:42px}.brand-lockup img{width:92px}.app-shell{padding:18px 14px 40px}}
main{width:min(760px,100%);margin:0 auto;padding:32px 20px 60px}
header{display:flex;align-items:center;justify-content:space-between;margin-bottom:36px}
.brand{display:flex;align-items:center;gap:11px;font-size:20px;font-weight:700;letter-spacing:-.7px}.brand img{width:42px;height:42px;object-fit:contain;flex:none}.brand-title{display:flex;flex-direction:column;line-height:1.15}.brand-title small{margin-top:4px;font-size:11px;font-weight:400;letter-spacing:0;color:#777}
.panel{background:#fff;border:1px solid #e7e7e4;border-radius:18px;padding:24px;box-shadow:0 8px 32px #11108}
h1{font-size:27px;letter-spacing:-1px;margin:0 0 6px}p.sub{margin:0 0 24px;color:#737373}
label{display:block;font-weight:600;font-size:13px;margin:18px 0 7px}
input,select{width:100%;height:46px;border:1px solid #d9d9d5;border-radius:10px;padding:0 12px;font:inherit;background:#fff;color:#171717}
input:focus,select:focus{outline:2px solid #aaa;outline-offset:1px}
.presets{display:grid;grid-template-columns:repeat(3,1fr);gap:9px}
.preset{height:42px;border:1px solid #ddd;border-radius:9px;background:white;font:inherit;cursor:pointer}
.preset.active{border-color:#171717;background:#171717;color:white}
.dimensions{display:grid;grid-template-columns:1fr 1fr;gap:12px}
.options{display:flex;align-items:center;gap:10px;flex-wrap:wrap;margin:16px 0}
.options label{display:flex;align-items:center;gap:8px;margin:0;font-weight:500}
.options input{width:17px;height:17px}
.primary{width:100%;height:49px;border:0;border-radius:10px;background:#171717;color:white;font:600 15px inherit;cursor:pointer;margin-top:12px}
.primary:disabled{opacity:.55;cursor:wait}
.secondary{border:1px solid #ddd;background:#fff;color:#222;border-radius:9px;padding:9px 13px;font:inherit;cursor:pointer}
.status{margin-top:14px;color:#666;font-size:13px;min-height:20px}
.preview{display:none;margin-top:24px;border-top:1px solid #eee;padding-top:20px}
.preview img{display:block;max-width:100%;max-height:620px;object-fit:contain;margin:14px auto;border:1px solid #eee;border-radius:8px;background:#f4f4f4}
.recording-controls{margin-top:22px;padding-top:18px;border-top:1px solid #eee}
.capture-actions{display:grid;grid-template-columns:1fr;gap:9px;margin-top:12px}.capture-actions .primary,.capture-actions .secondary{width:100%;margin:0;min-height:46px;height:auto;padding:12px 14px;font:600 14px system-ui}
.recording-controls .secondary{width:100%;height:46px;font-weight:600}
.video-preview{margin-top:18px}
.video-preview video{display:block;width:100%;max-height:520px;background:#111;border-radius:10px;margin:12px 0}
.video-actions{display:flex;gap:10px;align-items:center;flex-wrap:wrap}

.preview-actions{display:flex;gap:10px;flex-wrap:wrap}
.small{font-size:12px;color:#888;margin-top:22px}
#login{max-width:420px;margin:12vh auto}#app[hidden],#login[hidden]{display:none}
@media(max-width:520px){main{padding:22px 14px 40px}.panel{padding:19px}h1{font-size:24px}}
</style></head>
<body>
<section id="welcome" class="intro">
 <div class="intro-wrap">
  <nav class="topbar"><div class="brand-lockup"><img src="/brand/christoway-logo.webp" alt="Christo Way"><div class="brand-name">SNAPSHOTS<small>Website capture studio</small></div></div><div class="top-actions"><span class="private-label">PRIVATE ACCESS</span><button type="button" class="menu-toggle" id="menuToggle" aria-label="Open navigation menu" aria-expanded="false"><span></span><span></span></button></div></nav>
  <div class="hero"><div><div class="gold-line"></div><h1>See every page.<br>Capture every detail.</h1><p>Snapshots makes it simple to capture clean website screenshots, save separate page sections and record smooth walkthrough videos.</p><button class="gold-button" id="getStarted">Get started <span aria-hidden="true">&nbsp;→</span></button><div class="private-note"><strong style="color:#222">Private application.</strong> Snapshots is currently restricted. Only people with the access password can enter the capture dashboard.</div><div class="intro-links"><a href="/about" data-page="about">About Snapshots</a><a href="/faq" data-page="faq">Frequently asked questions</a></div></div><div class="hero-media"><img src="/brand/snapshots-banner.webp" alt="Snapshots website screenshots and screen recording"></div></div>
 </div><footer class="made-by">A focused utility, made by <img src="/brand/christoway-logo.webp" alt="Christo Way"> Christo Way</footer>
</section>
<section id="aboutPage" class="info-page"><button class="back-link" data-back>← Back</button><h1>About Snapshots</h1><p>Snapshots is a private website-capture utility created by Christo Way. It helps you capture website screenshots at selected viewport sizes, split long pages into separate images, and record short walkthrough videos.</p><p>It is designed to keep the workflow straightforward: enter a website address, choose your viewport and capture method, then save the result.</p><p><strong>Snapshots is currently private.</strong> Dashboard access requires a password.</p></section>
<section id="faqPage" class="info-page"><button class="back-link" data-back>← Back</button><h1>Frequently asked questions</h1><h2>Is Snapshots publicly available?</h2><p>No. It is currently private and requires an access password.</p><h2>What screenshot options are available?</h2><p>You can capture the full webpage as one image, capture only the currently visible screen, or split a long page into separate viewport-sized screenshots saved together in a ZIP file. When using the interactive browser, the visible-screen capture uses the exact page position you have scrolled to.</p><h2>How does screen recording work?</h2><p>Choose a recording duration and use the single Record screen button. If Allow automatic scrolling is turned off, Snapshots records only the screen currently visible in the interactive browser. If it is turned on, recording begins from your current scroll position and automatically moves down to the end of the page. The original recording is a silent WebM video. Where supported, you can also prepare an H.264 MP4 copy.</p><h2>How do I capture a particular section?</h2><p>Open the interactive browser and drag the page to the section you want. Close the live view to return to Snapshots; your browser session remains available for capture and recording. Choose Capture only this screen for a still image, or turn off Allow automatic scrolling and press Record screen for a video of that visible section.</p><h2>Does it work on mobile?</h2><p>Yes. The interface is responsive and can be installed from a supported browser when the install option is available.</p><h2>Who made Snapshots?</h2><p>Snapshots was made by Christo Way.</p></section>
<main class="app-shell" id="appShell" hidden>
<header><div class="brand"><img src="/brand/snapshots-icon-192.png" alt="Snapshots app icon"><span class="brand-title">SNAPSHOTS <small>/ by Christo Way</small></span></div><button type="button" class="menu-toggle" id="appMenuToggle" aria-label="Open navigation menu" aria-expanded="false"><span></span><span></span></button></header>
<section id="login" class="panel" hidden><h1>Private dashboard</h1><p class="sub">Sign in to use your screenshot service.</p>
<form id="loginForm"><label for="password">Dashboard password</label><input id="password" type="password" autocomplete="current-password" required><button class="primary" id="loginBtn">Sign in</button></form><div class="status" id="loginStatus"></div></section>
<section id="app" hidden><div class="panel">
<div class="capture-intro"><div class="capture-kicker">Your capture workspace</div><h1>Bring a website into focus.</h1><p>Enter a public website, choose how you want it framed, then capture a clean image or record a walkthrough. Start with the three quick steps below.</p><div class="capture-steps"><div class="capture-step"><b>01 · Add a website</b><span>Paste the page address.</span></div><div class="capture-step"><b>02 · Set the view</b><span>Choose mobile, tablet or desktop.</span></div><div class="capture-step"><b>03 · Capture</b><span>Save a screenshot or MP4.</span></div></div></div>
<section class="recording-controls" style="margin:0 0 22px;padding:0 0 18px;border:0;border-bottom:1px solid #eee">
<strong>Interactive browser</strong><p class="sub" style="margin:5px 0 12px">Open the website in the full-screen in-app browser. Drag the page to the exact section you want, then close the view to return to your capture controls.</p>
<label for="browseUrl">Website to browse</label><input id="browseUrl" type="url" placeholder="https://example.com">
<div class="video-actions" style="margin-top:10px"><button type="button" class="secondary" id="browseBtn">Open interactive browser</button><button type="button" class="secondary" id="closeBrowseBtn" disabled>Close browser session</button></div>
<div class="status" id="browseStatus" role="status">No interactive browser session open.</div>
<div class="small">Drag the website up or down in the live view to scroll. Capture screenshot saves the visible screen at your stopping point. Record with auto-scroll off to record that view only, or leave it on to record downward from your current position.</div>
</section>
<form id="captureForm">
<label for="url">Website URL</label><input id="url" type="url" placeholder="https://example.com" required>
<label>Viewport preset</label><div class="presets">
<button type="button" class="preset active" data-preset="mobile">Mobile</button>
<button type="button" class="preset" data-preset="tablet">Tablet</button>
<button type="button" class="preset" data-preset="desktop">Desktop</button>
</div>
<div class="dimensions"><div><label for="width">Width (px)</label><input id="width" type="number" min="320" max="2560" value="390" required></div>
<div><label for="height">Height (px)</label><input id="height" type="number" min="320" max="4000" value="844" required></div></div>
<label for="scale">Image quality / scale</label><select id="scale"><option value="1">1× — smaller file</option><option value="2" selected>2× — recommended</option><option value="3">3× — highest resolution</option></select>
<div class="capture-actions">
<button type="button" class="primary" id="captureFullBtn">Capture full page</button>
<button type="button" class="secondary" id="captureScreenBtn">Capture only this screen</button>
<button type="button" class="secondary" id="captureSplitBtn">Split page · Download ZIP</button>
</div>
</form>
<div class="recording-controls">
<label for="recordDuration">Screen recording duration</label>
<select id="recordDuration"><option value="5">5 seconds</option><option value="10" selected>10 seconds</option><option value="15">15 seconds</option><option value="20">20 seconds</option></select>
<div class="options" style="margin:12px 0 8px"><label><input id="autoScroll" type="checkbox" checked> Allow automatic scrolling</label></div>
<div class="small" style="margin-top:4px">Turn this on to record from your current browser position down to the end. Turn it off to record only the screen currently visible.</div>
<button type="button" class="secondary" id="recordBtn" style="width:100%;height:46px;margin-top:12px;font-weight:600">Record screen</button>
<div class="status" id="recordStatus" role="status"></div>
<div class="video-preview" id="videoPreview" style="display:none"><strong>Recording ready</strong><div id="videoMeta" class="small"></div><video id="recordedVideo" controls playsinline></video><div class="video-actions"><a id="videoDownload" class="secondary" download="website-recording.webm">Save MP4</a><button type="button" id="convertBtn" class="secondary">Prepare Android-compatible MP4</button></div><div class="small" id="convertStatus"></div></div>
</div>
<div class="status" id="status" role="status"></div>
<div class="preview" id="preview"><strong>Screenshot ready</strong><div id="meta" class="small"></div><img id="shot" alt="Captured website screenshot"><div class="preview-actions"><a id="download" class="secondary" download="website-snapshot.png">Save PNG</a><button id="again" class="secondary">Capture another</button></div></div>
</div><p class="small">Only capture websites you are authorized to access. Private and local network addresses are blocked.</p></section>
</main>
<nav class="site-menu" id="siteMenu" aria-hidden="true"><a href="/about" data-page="about">About Snapshots</a><a href="/faq" data-page="faq">Frequently asked questions</a><button type="button" id="logout" class="secondary" style="width:100%;text-align:left;margin-top:5px">Sign out</button></nav>
<div class="browser-viewer" id="browserViewer" hidden style="position:fixed;inset:0;z-index:1000;background:#101010;color:#fff;display:flex;flex-direction:column"><div class="browser-viewer-bar" style="height:54px;flex:none;display:flex;align-items:center;justify-content:space-between;padding:0 16px;background:#171717;border-bottom:1px solid #333"><strong>SNAPSHOTS · LIVE WEBSITE</strong><button type="button" id="closeBrowserView" style="border:1px solid #555;border-radius:7px;background:#222;color:#fff;padding:9px 15px">Done</button></div><iframe id="browserLiveFrame" title="Interactive website browser" allow="clipboard-read; clipboard-write; fullscreen" style="display:block;flex:1;width:100%;height:100%;border:0;background:#fff"></iframe><div class="browser-viewer-status" id="browserViewerStatus" style="flex:none;min-height:30px;padding:7px 12px;text-align:center;color:#bbb;font-size:12px;background:#171717">Connecting to private browser…</div></div>
<script>
const $=id=>document.getElementById(id);
const welcome=$('welcome'),aboutPage=$('aboutPage'),faqPage=$('faqPage'),appShell=$('appShell');
function closeMenu(){const m=$('siteMenu');m.classList.remove('open');m.setAttribute('aria-hidden','true');[ $('menuToggle'),$('appMenuToggle') ].forEach(b=>{if(b){b.setAttribute('aria-expanded','false');b.setAttribute('aria-label','Open navigation menu');}});}
function toggleMenu(){const m=$('siteMenu'),open=!m.classList.contains('open');m.classList.toggle('open',open);m.setAttribute('aria-hidden',String(!open));[ $('menuToggle'),$('appMenuToggle') ].forEach(x=>{if(x){x.setAttribute('aria-expanded',String(open));x.setAttribute('aria-label',open?'Close navigation menu':'Open navigation menu');}});}
function showInfo(which){welcome.style.display='none';aboutPage.style.display=which==='about'?'block':'none';faqPage.style.display=which==='faq'?'block':'none';appShell.hidden=true;closeMenu();window.scrollTo(0,0);}
$('menuToggle').addEventListener('click',e=>{e.stopPropagation();toggleMenu();});
$('appMenuToggle').addEventListener('click',e=>{e.stopPropagation();toggleMenu();});
document.addEventListener('click',e=>{if(!$('siteMenu').contains(e.target)&&!$('menuToggle').contains(e.target)&&!$('appMenuToggle').contains(e.target))closeMenu();});
document.querySelectorAll('[data-page]').forEach(a=>a.addEventListener('click',e=>{e.preventDefault();showInfo(a.dataset.page);}));
document.querySelectorAll('[data-back]').forEach(b=>b.addEventListener('click',()=>{aboutPage.style.display='none';faqPage.style.display='none';welcome.style.display='flex';}));
$('getStarted').addEventListener('click',()=>{welcome.style.display='none';appShell.hidden=false;login.hidden=false;app.hidden=true;$('password').focus();});

const login=$('login'),app=$('app'),logout=$('logout');
async function check(){try{const r=await fetch('/api/session');const d=await r.json();if(d.authenticated){welcome.style.display='none';aboutPage.style.display='none';faqPage.style.display='none';appShell.hidden=false;login.hidden=true;app.hidden=false;logout.hidden=false;}else{welcome.style.display='flex';appShell.hidden=true;login.hidden=false;app.hidden=true;logout.hidden=true;}}catch{welcome.style.display='flex';appShell.hidden=true;}}
$('loginForm').addEventListener('submit',async e=>{e.preventDefault();$('loginBtn').disabled=true;$('loginStatus').textContent='Signing in…';try{const r=await fetch('/api/login',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({password:$('password').value})});const d=await r.json();if(!r.ok)throw Error(d.error||'Sign-in failed');$('password').value='';$('loginStatus').textContent='';await check();}catch(err){$('loginStatus').textContent=err.message;}finally{$('loginBtn').disabled=false;}});
logout.addEventListener('click',async()=>{closeMenu();await fetch('/api/logout',{method:'POST'});$('preview').style.display='none';await check();});
// Obsolete checkbox listeners removed; capture modes now use dedicated buttons.
const presets={mobile:[390,844],tablet:[820,1180],desktop:[1440,1000]};
document.querySelectorAll('[data-preset]').forEach(b=>b.addEventListener('click',()=>{document.querySelectorAll('[data-preset]').forEach(x=>x.classList.toggle('active',x===b));const d=presets[b.dataset.preset];$('width').value=d[0];$('height').value=d[1];}));
$('width').addEventListener('input',()=>document.querySelectorAll('[data-preset]').forEach(x=>x.classList.remove('active')));
$('height').addEventListener('input',()=>document.querySelectorAll('[data-preset]').forEach(x=>x.classList.remove('active')));
let activeBrowserSession=null;
const captureButtons=[$('captureFullBtn'),$('captureScreenBtn'),$('captureSplitBtn')];
async function runCapture(mode){
 const btn=mode==='full'?$('captureFullBtn'):mode==='screen'?$('captureScreenBtn'):$('captureSplitBtn');
 const url=$('url').value.trim();
 if(!url){$('status').textContent='Enter a website URL first.';$('url').focus();return;}
 captureButtons.forEach(x=>x.disabled=true);btn.textContent='Capturing…';$('status').textContent=mode==='full'?'Capturing the full page…':mode==='split'?'Creating separate page screenshots…':'Capturing the current visible screen…';$('preview').style.display='none';
 try{
  const split=mode==='split',fullPage=mode==='full',interactive=!!activeBrowserSession;
  const endpoint=interactive?(split?'/api/capture-current-split':'/api/capture-current'):(split?'/api/capture-split':'/api/capture');
  const r=await fetch(endpoint,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({url,width:Number($('width').value),height:Number($('height').value),scale:Number($('scale').value),fullPage,...(interactive?activeBrowserSession:{})})});
  if(!r.ok){let m='Capture failed';try{const d=await r.json();m=(d.error||m)+(d.detail?': '+d.detail:'');}catch{}throw Error(m);}
  const blob=await r.blob(),objectUrl=URL.createObjectURL(blob),host=(new URL(url)).hostname.replace(/[^a-z0-9.-]/gi,'-')||'website';
  if(split){if(!blob.type.includes('zip'))throw Error('The server did not return a ZIP archive.');const a=document.createElement('a');a.href=objectUrl;a.download=host+'-screenshots.zip';a.click();$('status').textContent='Split-page screenshots saved as a ZIP file.';}
  else{if(!blob.type.includes('image/png'))throw Error('The server did not return a PNG image.');$('shot').src=objectUrl;$('download').href=objectUrl;$('download').download=host+(fullPage?'-full-page':'-screen')+'.png';$('meta').textContent=(fullPage?'Full page':'Visible screen')+' · '+(blob.size/1024).toFixed(1)+' KB PNG';$('preview').style.display='block';$('status').textContent='Capture completed.';}
 }catch(err){$('status').textContent=err.message;if(err.message==='Unauthorized')await check();}
 finally{captureButtons.forEach(x=>x.disabled=false);$('captureFullBtn').textContent='Capture full page';$('captureScreenBtn').textContent='Capture only this screen';$('captureSplitBtn').textContent='Split page · Download ZIP';}
}
$('captureFullBtn').addEventListener('click',()=>runCapture('full'));
$('captureScreenBtn').addEventListener('click',()=>runCapture('screen'));
$('captureSplitBtn').addEventListener('click',()=>runCapture('split'));
function closeBrowserView(){const frame=$('browserLiveFrame');if(frame)frame.src='about:blank';$('browserViewer').hidden=true;document.body.style.overflow='';}
function connectBrowserView(){
 closeBrowserView();$('browserViewer').hidden=false;document.body.style.overflow='hidden';$('browserViewerStatus').textContent='Connecting to private browser…';
 try{const live=new URL(activeBrowserSession.liveUrl);live.searchParams.set('ui','false');$('browserLiveFrame').src=live.toString();$('browserLiveFrame').onload=()=>{$('browserViewerStatus').textContent='Connected · Interact with the website directly';};}
 catch(error){$('browserViewerStatus').textContent='Live view unavailable: '+String(error.message||error);}
}
$('closeBrowserView').addEventListener('click',closeBrowserView);
const viewCanvas=$('browserViewerCanvas'),viewStage=$('browserViewerStage');
function viewCoords(e){const r=viewCanvas.getBoundingClientRect();return {x:Math.max(0,Math.min(Number($('width').value),(e.clientX-r.left)*Number($('width').value)/r.width)),y:Math.max(0,Math.min(Number($('height').value),(e.clientY-r.top)*Number($('height').value)/r.height))};}
viewStage.addEventListener('pointerdown',e=>{if(!browserViewSocket||browserViewSocket.readyState!==WebSocket.OPEN)return;e.preventDefault();browserPointerDown=true;viewStage.setPointerCapture(e.pointerId);const p=viewCoords(e);sendBrowserTouch('touchStart',p.x,p.y);});
viewStage.addEventListener('pointermove',e=>{if(!browserPointerDown)return;e.preventDefault();const now=performance.now();if(now-lastTouchSent<22)return;lastTouchSent=now;const p=viewCoords(e);sendBrowserTouch('touchMove',p.x,p.y);});
function endBrowserPointer(){if(browserPointerDown){browserPointerDown=false;sendBrowserTouch('touchEnd',0,0);}}
viewStage.addEventListener('pointerup',endBrowserPointer);viewStage.addEventListener('pointercancel',endBrowserPointer);
function connectBrowserView(){
 closeBrowserView();$('browserViewer').hidden=false;document.body.style.overflow='hidden';$('browserViewerStatus').textContent='Connecting to private browser…';viewCanvas.width=Number($('width').value);viewCanvas.height=Number($('height').value);
 const p=new URLSearchParams({sessionId:activeBrowserSession.sessionId,targetId:activeBrowserSession.targetId,width:$('width').value,height:$('height').value,scale:$('scale').value});
 const ws=new WebSocket((location.protocol==='https:'?'wss://':'ws://')+location.host+'/api/browser-view?'+p.toString());browserViewSocket=ws;
 ws.onmessage=e=>{let d;try{d=JSON.parse(e.data);}catch{return;}if(d.type==='ready'){$('browserViewerStatus').textContent='Connected · Drag the page to scroll';return;}if(d.type==='frame'){const img=new Image();img.onload=()=>{const c=viewCanvas.getContext('2d');if(viewCanvas.width!==img.naturalWidth||viewCanvas.height!==img.naturalHeight){viewCanvas.width=img.naturalWidth;viewCanvas.height=img.naturalHeight;}c.drawImage(img,0,0,viewCanvas.width,viewCanvas.height);};img.src='data:image/jpeg;base64,'+d.data;return;}if(d.type==='error')$('browserViewerStatus').textContent=d.message||'Live view error.';};
 ws.onerror=()=>{$('browserViewerStatus').textContent='Live view connection failed.';};ws.onclose=()=>{if(browserViewSocket===ws){browserViewSocket=null;if(!$('browserViewer').hidden)$('browserViewerStatus').textContent='Live view disconnected.';}};
}
$('browseBtn').addEventListener('click',async()=>{
 const raw=$('browseUrl').value.trim()||$('url').value.trim();if(!raw){$('browseStatus').textContent='Enter a website URL first.';$('browseUrl').focus();return;}
 const btn=$('browseBtn');btn.disabled=true;btn.textContent='Starting browser…';$('browseStatus').textContent='Starting a private browser session…';
 try{const r=await fetch('/api/browse',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({url:raw,width:Number($('width').value),height:Number($('height').value),scale:Number($('scale').value)})});const d=await r.json();if(!r.ok)throw Error(d.detail||d.error||'Could not start browser session.');activeBrowserSession={sessionId:d.sessionId,targetId:d.targetId,liveUrl:d.liveUrl};$('url').value=raw;$('browseStatus').textContent='Browser ready. Website displayed inside Snapshots.';$('closeBrowseBtn').disabled=false;connectBrowserView();}
 catch(err){$('browseStatus').textContent=String(err.message||err);}finally{btn.disabled=false;btn.textContent='Open interactive browser';}
});
$('closeBrowseBtn').addEventListener('click',async()=>{
 if(!activeBrowserSession)return;
 closeBrowserView();
 const btn=$('closeBrowseBtn');btn.disabled=true;$('browseStatus').textContent='Closing browser session…';
 try{const r=await fetch('/api/browse-close',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(activeBrowserSession)});const d=await r.json();if(!r.ok)throw Error(d.error||'Could not close session.');activeBrowserSession=null;$('browseStatus').textContent='Browser session closed.';}
 catch(err){$('browseStatus').textContent=err.message;btn.disabled=false;}
});
$('captureForm').addEventListener('submit',e=>e.preventDefault());
let lastVideoUrl=null;
let convertedVideoUrl=null;
function supportedH264Mp4Type(){
  if(!window.MediaRecorder||!MediaRecorder.isTypeSupported)return '';
  return ['video/mp4;codecs=avc1.42E01E','video/mp4;codecs=avc1','video/mp4'].find(type=>MediaRecorder.isTypeSupported(type))||'';
}
$('convertBtn').addEventListener('click',async()=>{
  const btn=$('convertBtn'),video=$('recordedVideo'),status=$('convertStatus');
  const mime=supportedH264Mp4Type();
  if(!mime){status.textContent='This browser does not expose an H.264 MP4 encoder. The original recording is unchanged.';return;}
  if(typeof video.captureStream!=='function'&&typeof video.mozCaptureStream!=='function'){
    status.textContent='This browser cannot stream the preview into its video encoder. The original recording is unchanged.';return;
  }
  btn.disabled=true;btn.textContent='Converting…';status.textContent='Re-encoding the recording as H.264. Keep this page open.';
  let recorder,stream;
  try{
    video.pause();video.currentTime=0;
    stream=(video.captureStream||video.mozCaptureStream).call(video);
    const chunks=[];
    recorder=new MediaRecorder(stream,{mimeType:mime,videoBitsPerSecond:2500000});
    const finished=new Promise((resolve,reject)=>{
      recorder.addEventListener('dataavailable',e=>{if(e.data&&e.data.size)chunks.push(e.data);});
      recorder.addEventListener('error',e=>reject(e.error||new Error('H.264 encoding failed.')));
      recorder.addEventListener('stop',()=>resolve(),{once:true});
    });
    recorder.start(1000);
    await video.play();
    await new Promise((resolve,reject)=>{
      const onEnded=()=>{cleanup();resolve();};
      const onError=()=>{cleanup();reject(new Error('The preview could not be decoded during conversion.'));};
      const cleanup=()=>{video.removeEventListener('ended',onEnded);video.removeEventListener('error',onError);};
      video.addEventListener('ended',onEnded,{once:true});
      video.addEventListener('error',onError,{once:true});
    });
    if(recorder.state!=='inactive')recorder.stop();
    await finished;
    const blob=new Blob(chunks,{type:recorder.mimeType||mime});
    if(!blob.size||!blob.type.includes('mp4'))throw new Error('The browser did not produce an MP4 file.');
    if(convertedVideoUrl)URL.revokeObjectURL(convertedVideoUrl);
    convertedVideoUrl=URL.createObjectURL(blob);
    const host=(new URL($('url').value)).hostname.replace(/[^a-z0-9.-]/gi,'-');
    $('videoDownload').href=convertedVideoUrl;
    $('videoDownload').download=host+'-screen-recording-h264.mp4';
    $('videoMeta').textContent=$('recordDuration').value+' seconds · '+(blob.size/1024).toFixed(1)+' KB · H.264 MP4 (silent)';
    status.textContent='H.264 conversion completed. Save the converted MP4.';
    btn.textContent='H.264 MP4 ready';
  }catch(err){
    status.textContent='Conversion failed: '+err.message+' The original recording remains available.';
    btn.textContent='Retry H.264 conversion';
  }finally{
    stream?.getTracks().forEach(track=>track.stop());
    btn.disabled=false;
  }
});
async function runRecording(){
 const autoScroll=$('autoScroll').checked,btn=$('recordBtn');
 if(!$('url').value){$('recordStatus').textContent='Enter a website URL first.';$('url').focus();return;}
 btn.disabled=true;btn.textContent='Recording…';$('recordStatus').textContent=activeBrowserSession?(autoScroll?'Recording from your current browser position to the bottom…':'Recording only the current visible screen…'):'Opening the website and recording…';$('videoPreview').style.display='none';
 let ws,stream,recorder;
 try{
  const width=Number($('width').value),height=Number($('height').value),scale=Number($('scale').value),duration=Number($('recordDuration').value);
  const endpoint=new URL('/api/record-stream',location.href);endpoint.protocol=location.protocol==='https:'?'wss:':'ws:';
  for(const [key,value] of Object.entries({width,height,scale,duration,autoScroll:autoScroll?'1':'0',url:$('url').value,...(activeBrowserSession||{})}))if(value!==undefined)endpoint.searchParams.set(key,String(value));
  const canvas=document.createElement('canvas');const effectiveScale=Math.min(scale,4096/width,4096/height);canvas.width=Math.max(320,Math.floor(width*effectiveScale));canvas.height=Math.max(320,Math.floor(height*effectiveScale));
  const context=canvas.getContext('2d',{alpha:false});context.fillStyle='#fff';context.fillRect(0,0,canvas.width,canvas.height);
  const blob=await new Promise((resolve,reject)=>{
   let settled=false,receivedFrames=0;
   const finishError=error=>{if(settled)return;settled=true;try{ws?.close();}catch{};stream?.getTracks().forEach(track=>track.stop());reject(error instanceof Error?error:new Error(String(error)));};
   ws=new WebSocket(endpoint);
   ws.onmessage=event=>{
    let message;try{message=JSON.parse(event.data);}catch{return;}
    if(message.type==='ready'){
     try{
      if(!canvas.captureStream||!window.MediaRecorder)throw new Error('This browser cannot encode the streamed recording.');
      stream=canvas.captureStream(24);
      const mime=['video/webm;codecs=vp9','video/webm;codecs=vp8','video/webm'].find(type=>MediaRecorder.isTypeSupported(type));
      if(!mime)throw new Error('This browser does not support WebM video encoding.');
      const chunks=[];recorder=new MediaRecorder(stream,{mimeType:mime,videoBitsPerSecond:2500000});
      recorder.addEventListener('dataavailable',e=>{if(e.data&&e.data.size)chunks.push(e.data);});
      recorder.addEventListener('error',e=>finishError(e.error||new Error('Video encoding failed.')));
      recorder.addEventListener('stop',()=>{
       if(settled)return;settled=true;stream?.getTracks().forEach(track=>track.stop());
       const result=new Blob(chunks,{type:recorder.mimeType||'video/webm'});
       if(!result.size)reject(new Error('The browser returned an empty recording.'));else resolve(result);
      },{once:true});
      recorder.start(500);
     }catch(error){finishError(error);}
    }else if(message.type==='frame'&&message.data){
     const image=new Image();image.onload=()=>{context.drawImage(image,0,0,canvas.width,canvas.height);receivedFrames++;};image.src='data:image/jpeg;base64,'+message.data;
    }else if(message.type==='error'){finishError(new Error(message.message||'Screen recording failed.'));}
    else if(message.type==='done'){
     if(!receivedFrames){finishError(new Error('The browser did not send any recording frames.'));return;}
     if(recorder&&recorder.state!=='inactive')recorder.stop();else finishError(new Error('Recording did not start.'));
    }
   };
   ws.onerror=()=>finishError(new Error('The recording connection failed.'));
   ws.onclose=()=>{if(!settled&&(!recorder||recorder.state==='inactive'))finishError(new Error('The recording connection closed unexpectedly.'));};
  });
  if(lastVideoUrl)URL.revokeObjectURL(lastVideoUrl);
  lastVideoUrl=URL.createObjectURL(blob);$('recordedVideo').src=lastVideoUrl;$('videoDownload').href=lastVideoUrl;
  const host=(new URL($('url').value)).hostname.replace(/[^a-z0-9.-]/gi,'-');$('videoDownload').download=host+(autoScroll?'-from-position-to-end':'-current-screen')+'.webm';
  $('videoMeta').textContent=duration+' seconds · '+(blob.size/1024).toFixed(1)+' KB · WebM video (silent)';
  $('videoPreview').style.display='block';$('recordStatus').textContent='Recording completed.';$('convertStatus').textContent=supportedH264Mp4Type()&&typeof $('recordedVideo').captureStream==='function'?'H.264 export is available on this browser.':'H.264 export is not available in this browser; the WebM recording is unchanged.';$('convertBtn').disabled=!supportedH264Mp4Type()||typeof $('recordedVideo').captureStream!=='function';$('convertBtn').textContent='Prepare Android-compatible MP4';
 }catch(err){$('recordStatus').textContent=err.message;if(err.message==='Unauthorized')await check();}
 finally{try{ws?.close();}catch{};btn.disabled=false;btn.textContent='Record screen';}
}
$('recordBtn').addEventListener('click',runRecording);
$('again').addEventListener('click',()=>$('url').focus());
if('serviceWorker' in navigator){window.addEventListener('load',()=>navigator.serviceWorker.register('/sw.js',{updateViaCache:'none'}).catch(()=>{}));}
check();
</script></body></html>`;

function isPrivateIPv4(host) {
  const parts = host.split(".").map(Number);
  if (parts.length !== 4 || parts.some((n) => !Number.isInteger(n) || n < 0 || n > 255)) return false;
  const [a, b] = parts;
  return a === 10 || a === 127 || a === 0 || (a === 169 && b === 254) ||
    (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168) ||
    (a === 100 && b >= 64 && b <= 127);
}

function validateTarget(raw) {
  let target;
  try { target = new URL(raw); } catch { throw new Error("Provide a valid website URL."); }
  if (!["http:", "https:"].includes(target.protocol)) throw new Error("Only HTTP and HTTPS websites are supported.");
  if (target.username || target.password) throw new Error("URLs containing embedded credentials are not allowed.");
  const host = target.hostname.toLowerCase().replace(/^\[|\]$/g, "");
  if (host === "localhost" || host.endsWith(".localhost") || host.endsWith(".local") ||
      host === "::1" || host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80:") ||
      isPrivateIPv4(host)) throw new Error("Private and local network addresses are not allowed.");
  return target;
}

const encoder = new TextEncoder();
function toBase64Url(bytes) {
  let binary = "";
  for (const b of bytes) binary += String.fromCharCode(b);
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}
function fromBase64Url(value) {
  const base = value.replace(/-/g, "+").replace(/_/g, "/");
  const binary = atob(base + "=".repeat((4 - base.length % 4) % 4));
  return Uint8Array.from(binary, c => c.charCodeAt(0));
}
async function signSession(exp, secret) {
  const key = await crypto.subtle.importKey("raw", encoder.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign", "verify"]);
  const signature = await crypto.subtle.sign("HMAC", key, encoder.encode(String(exp)));
  return toBase64Url(new Uint8Array(signature));
}
async function hasSession(request, secret) {
  if (!secret) return false;
  const cookies = request.headers.get("Cookie") || "";
  const raw = cookies.split(";").map(v => v.trim()).find(v => v.startsWith("snap_session="))?.slice("snap_session=".length);
  if (!raw) return false;
  const [expText, signature] = raw.split(".");
  const exp = Number(expText);
  if (!Number.isFinite(exp) || exp < Date.now() || !signature) return false;
  try {
    const key = await crypto.subtle.importKey("raw", encoder.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["verify"]);
    return await crypto.subtle.verify("HMAC", key, fromBase64Url(signature), encoder.encode(String(exp)));
  } catch { return false; }
}


function makeZip(files) {
  const crcTable = new Uint32Array(256);
  for (let n=0;n<256;n++){let c=n;for(let k=0;k<8;k++)c=(c&1)?(0xedb88320^(c>>>1)):(c>>>1);crcTable[n]=c>>>0;}
  const crc32 = bytes => {let c=0xffffffff;for(const b of bytes)c=crcTable[(c^b)&255]^(c>>>8);return (c^0xffffffff)>>>0;};
  const enc = new TextEncoder(), local=[], central=[]; let offset=0;
  const u16=(v)=>new Uint8Array([v&255,(v>>>8)&255]);
  const u32=(v)=>new Uint8Array([v&255,(v>>>8)&255,(v>>>16)&255,(v>>>24)&255]);
  const join=parts=>{const out=new Uint8Array(parts.reduce((n,p)=>n+p.length,0));let at=0;for(const p of parts){out.set(p,at);at+=p.length;}return out;};
  for(const file of files){
    const name=enc.encode(file.name), data=file.data, crc=crc32(data);
    const lh=join([u32(0x04034b50),u16(20),u16(0),u16(0),u16(0),u16(0),u32(crc),u32(data.length),u32(data.length),u16(name.length),u16(0),name]);
    local.push(lh,data);
    const ch=join([u32(0x02014b50),u16(20),u16(20),u16(0),u16(0),u16(0),u16(0),u32(crc),u32(data.length),u32(data.length),u16(name.length),u16(0),u16(0),u16(0),u16(0),u32(0),u32(offset),name]);
    central.push(ch); offset+=lh.length+data.length;
  }
  const cd=join(central), body=join(local);
  return join([body,cd,u32(0x06054b50),u16(0),u16(0),u16(files.length),u16(files.length),u32(cd.length),u32(body.length),u16(0)]);
}

async function captureSegments(target, width, height, scale, env, existingSession = null) {
  const session = existingSession ? {sessionId:existingSession.sessionId,targets:[{id:existingSession.targetId,type:"page"}]} : await env.BROWSER.acquire({targets:true,keepAlive:180000});
  const sessionId=session.sessionId; const closeWhenDone=!existingSession; let socket, nextId=0; const pending=new Map();
  const send=(method,params={})=>{const id=++nextId;return new Promise((resolve,reject)=>{const timer=setTimeout(()=>{pending.delete(id);reject(new Error("CDP timeout: "+method));},20000);pending.set(id,{resolve,reject,timer});try{socket.send(JSON.stringify({id,method,params}));}catch(e){clearTimeout(timer);pending.delete(id);reject(e);}});};
  try{
    const page=(session.targets||[]).find(t=>t.type==="page");if(!page)throw new Error("Browser session did not return a page target.");
    const connection=await env.BROWSER.connectSession(sessionId,{targetId:page.id});
    const upgrade=await connection.webSocket.fetch("http://host",{headers:{Upgrade:"websocket"}});
    if(!upgrade.webSocket)throw new Error("Browser did not return a CDP WebSocket.");
    socket=upgrade.webSocket;socket.accept();
    socket.addEventListener("message",event=>{let msg;try{msg=JSON.parse(String(event.data));}catch{return;}if(msg.id&&pending.has(msg.id)){const p=pending.get(msg.id);pending.delete(msg.id);clearTimeout(p.timer);if(msg.error)p.reject(new Error(msg.error.message||"Browser command failed."));else p.resolve(msg.result||{});}});
    socket.addEventListener("close",()=>{for(const p of pending.values()){clearTimeout(p.timer);p.reject(new Error("Browser connection closed."));}pending.clear();});
    await send("Page.enable");
    await send("Emulation.setDeviceMetricsOverride",{width,height,deviceScaleFactor:scale,mobile:width<=600,screenWidth:width,screenHeight:height});
    if(!existingSession){await send("Page.navigate",{url:target.toString()});await new Promise(r=>setTimeout(r,1600));}
    await send("Runtime.evaluate",{expression:"for(const el of [document.documentElement,document.body]){if(el){el.style.setProperty(\"scroll-behavior\",\"auto\",\"important\");el.style.setProperty(\"scroll-snap-type\",\"none\",\"important\");el.style.setProperty(\"overflow-anchor\",\"none\",\"important\");}}"});
    const metrics=await send("Page.getLayoutMetrics");
    const pageHeight=Math.ceil(metrics.cssContentSize?.height||metrics.contentSize?.height||height);
    if(pageHeight>height*50)throw new Error("This page is too long to split into the 50-image limit. Increase the viewport height.");
    const count=Math.max(1,Math.ceil(pageHeight/height));
    const files=[];
    for(let i=0;i<count;i++){
      const y=i*height;
      await send("Runtime.evaluate",{expression:"window.scrollTo(0,"+y+")"});
      await new Promise(r=>setTimeout(r,220));
      const shot=await send("Page.captureScreenshot",{format:"png",fromSurface:true,captureBeyondViewport:false});
      if(!shot.data)throw new Error("A screenshot segment was empty.");
      const raw=atob(shot.data), bytes=new Uint8Array(raw.length);
      for(let j=0;j<raw.length;j++)bytes[j]=raw.charCodeAt(j);
      files.push({name:"screenshot-"+String(i+1).padStart(2,"0")+".png",data:bytes});
    }
    return makeZip(files);
  }finally{try{socket?.close();}catch{} if(closeWhenDone)await env.BROWSER.closeSession(sessionId).catch(()=>{});}
}

async function capture(target, width, height, scale, fullPage, env) {
  const screenshot = await env.BROWSER.quickAction("screenshot", {
    url: target.toString(),
    viewport: { width, height, deviceScaleFactor: scale, isMobile: width <= 600, hasTouch: width <= 600 },
    screenshotOptions: { type: "png", fullPage },
    gotoOptions: { waitUntil: "domcontentloaded", timeout: 45000 },
    waitForTimeout: 1400,
    actionTimeout: 60000,
  });
  const bytes = await screenshot.arrayBuffer();
  const filename = (target.hostname.replace(/[^a-z0-9.-]/gi, "-") || "website") + "-snapshot.png";
  return new Response(bytes, { status: screenshot.status || 200, headers: {
    "Content-Type": "image/png", "Content-Disposition": `attachment; filename="${filename}"`,
    "Cache-Control": "no-store",
  }});
}

async function recordWebsite(target, width, height, scale, duration, autoScroll, env, existingSession = null) {
  const durationMs = duration * 1000;
  const session = existingSession ? { sessionId: existingSession.sessionId, targets: [{ id: existingSession.targetId, type: 'page' }] } : await env.BROWSER.acquire({ targets: true, keepAlive: Math.min(1200000, durationMs + 60000) });
  const sessionId = session.sessionId;
  const closeWhenDone = !existingSession;
  let socket;
  let nextId = 0;
  const pending = new Map();
  const send = (method, params = {}) => {
    const id = ++nextId;
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => { pending.delete(id); reject(new Error("CDP timeout: " + method)); }, 20000);
      pending.set(id, { resolve, reject, timer });
      try { socket.send(JSON.stringify({ id, method, params })); }
      catch (error) { clearTimeout(timer); pending.delete(id); reject(error); }
    });
  };
  try {
    const pageTarget = (session.targets || []).find(t => t.type === "page");
    if (!pageTarget) throw new Error("Browser session did not return a page target.");
    const connection = await env.BROWSER.connectSession(sessionId, { targetId: pageTarget.id });
    const upgrade = await connection.webSocket.fetch("http://host", { headers: { Upgrade: "websocket" } });
    if (!upgrade.webSocket) throw new Error("Browser Run did not return a CDP WebSocket.");
    socket = upgrade.webSocket;
    socket.accept();
    socket.addEventListener("message", event => {
      let msg;
      try { msg = JSON.parse(String(event.data)); } catch { return; }
      if (msg.id && pending.has(msg.id)) {
        const item = pending.get(msg.id); pending.delete(msg.id); clearTimeout(item.timer);
        if (msg.error) item.reject(new Error(msg.error.message || "Browser command failed."));
        else item.resolve(msg.result || {});
      }
    });
    socket.addEventListener("close", () => {
      for (const item of pending.values()) { clearTimeout(item.timer); item.reject(new Error("Browser connection closed.")); }
      pending.clear();
    });
    await send("Page.enable");
    await send("Emulation.setDeviceMetricsOverride", {
      width, height, deviceScaleFactor: scale, mobile: width <= 600,
      screenWidth: width, screenHeight: height,
    });
    if (!existingSession) { await send("Page.navigate", { url: target.toString() }); await new Promise(resolve => setTimeout(resolve, 1400)); }
    const effectiveScale = Math.min(scale, 4096 / width, 4096 / height, Math.sqrt(16000000 / (width * height)));
    const maxWidth = Math.max(2, Math.floor(width * effectiveScale / 2) * 2);
    const maxHeight = Math.max(2, Math.floor(height * effectiveScale / 2) * 2);
    const started = await send("Page.startScreenRecording", { audio: false, maxWidth, maxHeight, frameRate: 24 });
    if (!started.stream) throw new Error("The browser did not create a recording stream.");
    if (autoScroll) {
      const expression = `(() => {
        const root = document.scrollingElement || document.documentElement;
        const html = document.documentElement;
        const body = document.body;
        for (const el of [html, body, root]) {
          if (!el) continue;
          el.style.setProperty("scroll-behavior", "auto", "important");
          el.style.setProperty("scroll-snap-type", "none", "important");
          el.style.setProperty("overflow-anchor", "none", "important");
        }
        const duration = ${durationMs};
        const startScroll = Math.max(0, root.scrollTop || window.scrollY || 0);
        const maxScroll = Math.max(startScroll, root.scrollHeight - window.innerHeight);
        const distance = maxScroll - startScroll;
        const startedAt = performance.now();
        function step(now) {
          const progress = Math.min(1, Math.max(0, (now - startedAt) / duration));
          root.scrollTop = startScroll + distance * progress;
          if (progress < 1) requestAnimationFrame(step);
        }
        requestAnimationFrame(step);
        return { startScroll, maxScroll, duration };
      })()`;
      await send("Runtime.evaluate", { expression, returnByValue: true });
    }
    await new Promise(resolve => setTimeout(resolve, durationMs));
    const stopped = await send("Page.stopScreenRecording");
    const handle = stopped.stream || started.stream;
    const chunks = [];
    let totalBytes = 0, eof = false, reads = 0;
    while (!eof && reads < 512 && totalBytes < 32 * 1024 * 1024) {
      const chunk = await send("IO.read", { handle, size: 65536 });
      const bytes = chunk.base64Encoded
        ? Uint8Array.from(atob(chunk.data), c => c.charCodeAt(0))
        : Uint8Array.from(chunk.data || "", c => c.charCodeAt(0));
      if (bytes.length) { chunks.push(bytes); totalBytes += bytes.length; }
      eof = !!chunk.eof; reads++;
      if (!bytes.length && !eof) throw new Error("The recording stream stopped returning data before completion.");
    }
    await send("IO.close", { handle }).catch(() => {});
    if (!eof) throw new Error("Recording exceeded the 32 MB limit or the browser stream did not finish.");
    if (totalBytes < 16) throw new Error("The browser returned an empty recording.");
    const video = new Uint8Array(totalBytes);
    let offset = 0;
    for (const chunk of chunks) { video.set(chunk, offset); offset += chunk.length; }
    if (String.fromCharCode(video[4], video[5], video[6], video[7]) !== "ftyp") throw new Error("The browser returned an invalid MP4 file.");
    const filename = (target.hostname.replace(/[^a-z0-9.-]/gi, "-") || "website") + "-screen-recording.mp4";
    return new Response(video, { status: 200, headers: {
      "Content-Type": "video/mp4", "Content-Length": String(video.byteLength),
      "Content-Disposition": `attachment; filename="${filename}"`,
      "Cache-Control": "no-store", "X-Recording-Duration": String(duration),
    }});
  } finally {
    try { socket?.close(); } catch {}
    if (closeWhenDone) await env.BROWSER.closeSession(sessionId).catch(() => {});
  }
}


async function captureBrowserUseSegments(env, sessionId, targetId, width, height, scale) {
  const connection = await connectBrowserUseSession(env, sessionId, targetId);
  try {
    const send = connection.send;
    await send("Page.enable");
    await send("Emulation.setDeviceMetricsOverride", { width, height, deviceScaleFactor: scale, mobile: width <= 600, screenWidth: width, screenHeight: height });
    await send("Runtime.evaluate", { expression: "for(const el of [document.documentElement,document.body]){if(el){el.style.setProperty('scroll-behavior','auto','important');el.style.setProperty('scroll-snap-type','none','important');el.style.setProperty('overflow-anchor','none','important');}}" });
    const metrics = await send("Page.getLayoutMetrics");
    const pageHeight = Math.ceil(metrics.cssContentSize?.height || metrics.contentSize?.height || height);
    if (pageHeight > height * 50) throw new Error("This page is too long to split into the 50-image limit. Increase the viewport height.");
    const files = [];
    const count = Math.max(1, Math.ceil(pageHeight / height));
    for (let i = 0; i < count; i++) {
      await send("Runtime.evaluate", { expression: "window.scrollTo(0," + (i * height) + ")" });
      await new Promise(resolve => setTimeout(resolve, 220));
      const shot = await send("Page.captureScreenshot", { format: "png", fromSurface: true, captureBeyondViewport: false });
      if (!shot.data) throw new Error("A screenshot segment was empty.");
      const raw = atob(shot.data), bytes = new Uint8Array(raw.length);
      for (let j = 0; j < raw.length; j++) bytes[j] = raw.charCodeAt(j);
      files.push({ name: "screenshot-" + String(i + 1).padStart(2, "0") + ".png", data: bytes });
    }
    return makeZip(files);
  } finally { try { connection.socket.close(); } catch {} }
}

async function captureBrowserUsePage(target,width,height,scale,fullPage,env) {
  const opened=await createBrowserUseSession(env,width,height,scale,target.toString());
  let connection;
  try {
    connection=await connectBrowserUseSession(env,opened.sessionId,opened.targetId);
    await connection.send("Page.enable");
    const metrics=await connection.send("Page.getLayoutMetrics");
    const params={format:"png",fromSurface:true,captureBeyondViewport:fullPage};
    if(fullPage){const size=metrics.cssContentSize||metrics.contentSize;if(size)params.clip={x:0,y:0,width:size.width,height:size.height,scale:1};}
    const shot=await connection.send("Page.captureScreenshot",params);
    if(!shot.data)throw new Error("The browser returned an empty screenshot.");
    const raw=atob(shot.data),bytes=new Uint8Array(raw.length);for(let i=0;i<raw.length;i++)bytes[i]=raw.charCodeAt(i);
    const host=target.hostname.replace(/[^a-z0-9.-]/gi,"-")||"website";
    return new Response(bytes,{headers:{"Content-Type":"image/png","Content-Disposition":'attachment; filename="'+host+'-snapshot.png"',"Cache-Control":"no-store"}});
  } finally {
    try{connection?.socket.close();}catch{}
    await stopBrowserUseSession(env,opened.sessionId).catch(()=>{});
  }
}

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);
    // Support the existing secret binding, which was created with a trailing period.
    const dashboardPassword = env.DASHBOARD_PASSWORD || env["DASHBOARD_PASSWORD."];
    if (request.method === "OPTIONS") return new Response(null, { headers: corsHeaders });

    if (url.pathname === "/manifest.webmanifest") return new Response(JSON.stringify({id:"/",name:"Snapshots by Christo Way",short_name:"Snapshots",description:"Private website screenshot and screen recording studio.",start_url:"/",scope:"/",display:"standalone",display_override:["standalone","minimal-ui"],orientation:"any",background_color:"#ffffff",theme_color:"#101010",categories:["productivity","utilities"],prefer_related_applications:false,icons:[{src:"/brand/snapshots-icon-192.png",sizes:"192x192",type:"image/png",purpose:"any"},{src:"/brand/snapshots-icon-512.png",sizes:"512x512",type:"image/png",purpose:"any"},{src:"/brand/snapshots-icon-512.png",sizes:"512x512",type:"image/png",purpose:"maskable"}]}),{headers:{"Content-Type":"application/manifest+json; charset=utf-8","Cache-Control":"public, max-age=3600"}});
    if (url.pathname === "/sw.js") return new Response(`const CACHE="snapshots-shell-v3";const ASSETS=["/","/manifest.webmanifest","/app-icon.svg","/brand/christoway-logo.webp","/brand/snapshots-icon.webp","/brand/snapshots-banner.webp","/brand/snapshots-icon-192.png","/brand/snapshots-icon-512.png"];self.addEventListener("install",e=>e.waitUntil(caches.open(CACHE).then(c=>c.addAll(ASSETS)).then(()=>self.skipWaiting())));self.addEventListener("activate",e=>e.waitUntil(caches.keys().then(keys=>Promise.all(keys.filter(k=>k!==CACHE).map(k=>caches.delete(k)))).then(()=>self.clients.claim())));self.addEventListener("fetch",e=>{const u=new URL(e.request.url);if(e.request.method!=="GET"||u.origin!==location.origin||u.pathname.startsWith("/api/")||u.pathname==="/capture")return;if(e.request.mode==="navigate"){e.respondWith(fetch(e.request).then(response=>{caches.open(CACHE).then(cache=>cache.put("/",response.clone()));return response;}).catch(async()=>{const hit=await caches.match("/");return hit||new Response("Snapshots is offline. Reconnect and reload.",{status:503,headers:{"Content-Type":"text/plain"}});}));return;}if(ASSETS.includes(u.pathname))e.respondWith(caches.match(e.request).then(hit=>hit||fetch(e.request)));});`,{headers:{"Content-Type":"application/javascript; charset=utf-8","Cache-Control":"no-cache","Service-Worker-Allowed":"/"}});
    if (url.pathname === "/app-icon.svg") return new Response('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512"><rect width="512" height="512" rx="112" fill="#101010"/><rect x="72" y="118" width="368" height="276" rx="34" fill="none" stroke="#c6a34b" stroke-width="24"/><circle cx="256" cy="256" r="82" fill="none" stroke="#fff" stroke-width="24"/><circle cx="256" cy="256" r="28" fill="#c6a34b"/><path d="M128 80h96" stroke="#fff" stroke-width="18" stroke-linecap="round"/></svg>',{headers:{"Content-Type":"image/svg+xml","Cache-Control":"public, max-age=31536000, immutable"}});
    if (url.pathname.startsWith("/brand/")) { const asset=url.pathname.split("/").pop(); if(!["christoway-logo.webp","snapshots-icon.webp","snapshots-banner.webp","snapshots-icon-192.png","snapshots-icon-512.png"].includes(asset)) return new Response("Not found",{status:404}); const remote=await fetch("https://raw.githubusercontent.com/ericemamuzo-png/snapshots/main/public/brand/"+asset,{cf:{cacheEverything:true,cacheTtl:86400}}); if(!remote.ok)return new Response("Brand asset is being prepared.",{status:404}); const type=asset.endsWith(".png")?"image/png":"image/webp"; return new Response(remote.body,{headers:{"Content-Type":type,"Cache-Control":"public, max-age=86400, s-maxage=604800"}}); }
    if (url.pathname === "/" || url.pathname === "/dashboard") {
      return new Response(dashboard, { headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff" } });
    }
    if (url.pathname === "/health") return json({ service: "Snapshots", status: "ready" });

    if (url.pathname === "/api/session" && request.method === "GET") {
      return json({ authenticated: await hasSession(request, dashboardPassword) });
    }
    if (url.pathname === "/api/login" && request.method === "POST") {
      if (!dashboardPassword) return json({ error: "Dashboard password is not configured." }, 503);
      let body;
      try { body = await request.json(); } catch { return json({ error: "Invalid request." }, 400); }
      if (typeof body.password !== "string" || body.password.length < 1 || body.password !== dashboardPassword) {
        return json({ error: "Incorrect password." }, 401);
      }
      const exp = Date.now() + 8 * 60 * 60 * 1000;
      const signature = await signSession(exp, dashboardPassword);
      return json({ authenticated: true }, 200, { "Set-Cookie": `snap_session=${exp}.${signature}; HttpOnly; Secure; SameSite=Strict; Path=/; Max-Age=28800` });
    }
    if (url.pathname === "/api/logout" && request.method === "POST") {
      return json({ authenticated: false }, 200, { "Set-Cookie": "snap_session=; HttpOnly; Secure; SameSite=Strict; Path=/; Max-Age=0" });
    }
    if (url.pathname === "/api/browse" && request.method === "POST") {
      if (!await hasSession(request, dashboardPassword)) return json({ error: "Unauthorized" }, 401);
      let body; try { body = await request.json(); } catch { return json({ error: "Invalid request." }, 400); }
      let target; try { target = validateTarget(body.url || ""); } catch (error) { return json({ error: error.message }, 400); }
      const width=Number(body.width),height=Number(body.height),scale=Number(body.scale);
      if(!Number.isInteger(width)||width<320||width>2560||!Number.isInteger(height)||height<320||height>4000||![1,2,3].includes(scale)) return json({error:"Invalid viewport settings."},400);
      try {
        const session = await createBrowserUseSession(env, width, height, scale, target.toString());
        return json(session);
      } catch(error) {
        return json({error:"Could not open interactive browser.",detail:String(error?.message||error)},502);
      }
    }
    if (url.pathname === "/api/browse-close" && request.method === "POST") {
      if (!await hasSession(request, dashboardPassword)) return json({ error: "Unauthorized" }, 401);
      let body; try { body = await request.json(); } catch { return json({ error: "Invalid request." }, 400); }
      try { await stopBrowserUseSession(env, body.sessionId); return json({closed:true}); }
      catch(error) { return json({error:"Could not close browser session.",detail:String(error?.message||error)},502); }
    }
    if (url.pathname === "/api/capture-current-split" && request.method === "POST") {
      if (!await hasSession(request, dashboardPassword)) return json({ error: "Unauthorized" }, 401);
      let body; try { body = await request.json(); } catch { return json({ error: "Invalid request." }, 400); }
      if(typeof body.sessionId!=="string"||typeof body.targetId!=="string") return json({error:"Open an interactive browser first."},400);
      let target; try{target=validateTarget(body.url||"");}catch(error){return json({error:error.message},400);}
      const width=Number(body.width),height=Number(body.height),scale=Number(body.scale);
      if(!Number.isInteger(width)||width<320||width>2560||!Number.isInteger(height)||height<320||height>4000||![1,2,3].includes(scale))return json({error:"Invalid viewport settings."},400);
      try {
        const archive=await captureBrowserUseSegments(env,body.sessionId,body.targetId,width,height,scale);
        const filename=(target.hostname.replace(/[^a-z0-9.-]/gi,"-")||"website")+"-screenshots.zip";
        return new Response(archive,{status:200,headers:{"Content-Type":"application/zip","Content-Length":String(archive.length),"Content-Disposition":'attachment; filename="'+filename+'"',"Cache-Control":"no-store"}});
      } catch(error) { return json({error:"Interactive split screenshot failed.",detail:String(error?.message||error)},502); }
    }

    if (url.pathname === "/api/capture-current" && request.method === "POST") {
      if (!await hasSession(request, dashboardPassword)) return json({ error: "Unauthorized" }, 401);
      let body; try { body = await request.json(); } catch { return json({ error: "Invalid request." }, 400); }
      if(typeof body.sessionId!=="string"||typeof body.targetId!=="string") return json({error:"Open an interactive browser first."},400);
      let target; try { target=validateTarget(body.url||""); } catch(error) { return json({error:error.message},400); }
      const width=Number(body.width),height=Number(body.height),scale=Number(body.scale);
      if(!Number.isInteger(width)||width<320||width>2560||!Number.isInteger(height)||height<320||height>4000||![1,2,3].includes(scale)) return json({error:"Invalid viewport settings."},400);
      let connection;
      try {
        connection=await connectBrowserUseSession(env,body.sessionId,body.targetId);
        await connection.send("Page.enable");
        const metrics=await connection.send("Page.getLayoutMetrics");
        const params={format:"png",fromSurface:true,captureBeyondViewport:body.fullPage===true};
        if(body.fullPage===true){const size=metrics.cssContentSize||metrics.contentSize;if(size)params.clip={x:0,y:0,width:size.width,height:size.height,scale:1};}
        const shot=await connection.send("Page.captureScreenshot",params);
        if(!shot.data)throw new Error("The browser returned an empty screenshot.");
        const raw=atob(shot.data),bytes=new Uint8Array(raw.length);for(let i=0;i<raw.length;i++)bytes[i]=raw.charCodeAt(i);
        const host=target.hostname.replace(/[^a-z0-9.-]/gi,"-")||"website";
        return new Response(bytes,{headers:{"Content-Type":"image/png","Content-Disposition":'attachment; filename="'+host+'-interactive-snapshot.png"',"Cache-Control":"no-store"}});
      } catch(error) { return json({error:"Interactive screenshot failed.",detail:String(error?.message||error)},502); }
      finally { try{connection?.socket.close();}catch{} }
    }

    if (url.pathname === "/api/browser-view" && request.headers.get("Upgrade") === "websocket") {
      if (!await hasSession(request, dashboardPassword)) return json({ error: "Unauthorized" }, 401);
      const width=Number(url.searchParams.get("width")),height=Number(url.searchParams.get("height")),scale=Number(url.searchParams.get("scale"));
      const sessionId=url.searchParams.get("sessionId"),targetId=url.searchParams.get("targetId");
      if(!sessionId||!targetId||!Number.isInteger(width)||width<320||width>2560||!Number.isInteger(height)||height<320||height>4000||![1,2,3].includes(scale)) return json({error:"Invalid live-view settings."},400);
      try {
        const pair=new WebSocketPair(),client=pair[0],server=pair[1];server.accept();const safeSend=data=>{try{if(server.readyState===1)server.send(JSON.stringify(data));}catch{}};
        let connection=null;const closed=new Promise(resolve=>{server.addEventListener("close",resolve,{once:true});server.addEventListener("error",resolve,{once:true});});
        server.addEventListener("message",event=>{if(!connection)return;try{const data=JSON.parse(String(event.data));if(data.type!=="touch"||!["touchStart","touchMove","touchEnd"].includes(data.eventType))return;const points=Array.isArray(data.touchPoints)?data.touchPoints.slice(0,1):[];connection.send("Input.dispatchTouchEvent",{type:data.eventType,touchPoints:points}).catch(error=>safeSend({type:"error",message:String(error?.message||error)}));}catch{}});
        const task=(async()=>{try{connection=await connectBrowserUseSession(env,sessionId,targetId,message=>{if(message.method!=="Page.screencastFrame")return;const p=message.params||{};if(p.data)safeSend({type:"frame",data:p.data});if(p.sessionId)connection?.send("Page.screencastFrameAck",{sessionId:p.sessionId}).catch(()=>{});});await connection.send("Page.enable");await connection.send("Emulation.setTouchEmulationEnabled",{enabled:true,maxTouchPoints:1});const eff=Math.min(scale,4096/width,4096/height);await connection.send("Page.startScreencast",{format:"jpeg",quality:92,maxWidth:Math.max(320,Math.floor(width*eff)),maxHeight:Math.max(320,Math.floor(height*eff)),everyNthFrame:1});safeSend({type:"ready"});await closed;}catch(error){safeSend({type:"error",message:String(error?.message||error).slice(0,400)});}finally{try{await connection?.send("Page.stopScreencast");}catch{}try{connection?.socket.close();}catch{}try{server.close(1000,"Live view closed");}catch{}}})();
        ctx.waitUntil(task);return new Response(null,{status:101,webSocket:client});
      }catch(error){return json({error:"Could not open live browser view.",detail:String(error?.message||error)},502);}
    }

    if (url.pathname === "/api/record-stream" && request.headers.get("Upgrade") === "websocket") {
      if (!await hasSession(request, dashboardPassword)) return json({ error: "Unauthorized" }, 401);
      const width=Number(url.searchParams.get("width")),height=Number(url.searchParams.get("height")),scale=Number(url.searchParams.get("scale"));
      const duration=Number(url.searchParams.get("duration")),autoScroll=url.searchParams.get("autoScroll")==="1";
      if(!Number.isInteger(width)||width<320||width>2560||!Number.isInteger(height)||height<320||height>4000||![1,2,3].includes(scale)||![5,10,15,20].includes(duration)) return json({error:"Invalid recording settings."},400);
      let sessionId=url.searchParams.get("sessionId"),targetId=url.searchParams.get("targetId"),owned=false;
      try {
        if(!sessionId||!targetId) {
          const target=validateTarget(url.searchParams.get("url")||"");
          const opened=await createBrowserUseSession(env,width,height,scale,target.toString());
          sessionId=opened.sessionId;targetId=opened.targetId;owned=true;
        }
        const pair=new WebSocketPair(),client=pair[0],server=pair[1];
        server.accept();
        const safeSend=(data)=>{try{if(server.readyState===1)server.send(JSON.stringify(data));}catch{}};
        safeSend({type:"ready",sessionId,targetId});
        const task=(async()=>{
          try {
            await streamBrowserUseRecording(env,sessionId,targetId,width,height,scale,duration,autoScroll,data=>safeSend({type:"frame",data}));
            safeSend({type:"done"});
          } catch(error) {
            safeSend({type:"error",message:String(error?.message||error).slice(0,400)});
          } finally {
            if(owned) await stopBrowserUseSession(env,sessionId).catch(()=>{});
            try{server.close(1000,"Recording finished");}catch{}
          }
        })();
        ctx.waitUntil(task);
        return new Response(null,{status:101,webSocket:client});
      } catch(error) {
        return json({error:"Could not start screen recording.",detail:String(error?.message||error)},502);
      }
    }

    if (url.pathname === "/api/record" && request.method === "POST") {
      if (!await hasSession(request, dashboardPassword)) return json({ error: "Unauthorized" }, 401);
      let body;
      try { body = await request.json(); } catch { return json({ error: "Invalid request." }, 400); }
      let target;
      try { target = validateTarget(body.url || ""); } catch (error) { return json({ error: error.message }, 400); }
      const width = Number(body.width), height = Number(body.height), scale = Number(body.scale), duration = Number(body.duration);
      if (!Number.isInteger(width) || width < 320 || width > 2560 ||
          !Number.isInteger(height) || height < 320 || height > 4000 ||
          ![1, 2, 3].includes(scale) || ![5, 10, 15, 20].includes(duration)) {
        return json({ error: "Viewport, scale, or recording duration is outside the allowed range." }, 400);
      }
      try { const existing=body.sessionId&&body.targetId?{sessionId:body.sessionId,targetId:body.targetId}:null; return await recordWebsite(target, width, height, scale, duration, body.autoScroll === true, env, existing); }
      catch (error) { return json({ error: "Screen recording failed.", detail: String(error?.message || error) }, 502); }
    }


    if (url.pathname === "/api/capture-split" && request.method === "POST") {
      if (!await hasSession(request, dashboardPassword)) return json({ error: "Unauthorized" }, 401);
      let body; try { body = await request.json(); } catch { return json({ error: "Invalid request." }, 400); }
      let target; try { target = validateTarget(body.url || ""); } catch (error) { return json({ error: error.message }, 400); }
      const width=Number(body.width),height=Number(body.height),scale=Number(body.scale);
      if(!Number.isInteger(width)||width<320||width>2560||!Number.isInteger(height)||height<320||height>4000||![1,2,3].includes(scale)) return json({error:"Viewport or scale settings are outside the allowed range."},400);
      let opened;
      try {
        opened=await createBrowserUseSession(env,width,height,scale,target.toString());
        const archive=await captureBrowserUseSegments(env,opened.sessionId,opened.targetId,width,height,scale);
        const filename=(target.hostname.replace(/[^a-z0-9.-]/gi,"-")||"website")+"-screenshots.zip";
        return new Response(archive,{status:200,headers:{"Content-Type":"application/zip","Content-Length":String(archive.length),"Content-Disposition":'attachment; filename="'+filename+'"',"Cache-Control":"no-store"}});
      } catch(error) { return json({error:"Split screenshot capture failed.",detail:String(error?.message||error)},502); }
      finally { if(opened?.sessionId) await stopBrowserUseSession(env,opened.sessionId).catch(()=>{}); }
    }

    if (url.pathname === "/api/capture" && request.method === "POST") {
      if (!await hasSession(request, dashboardPassword)) return json({ error: "Unauthorized" }, 401);
      let body; try { body = await request.json(); } catch { return json({ error: "Invalid request." }, 400); }
      let target; try { target = validateTarget(body.url || ""); } catch (error) { return json({ error: error.message }, 400); }
      const width=Number(body.width),height=Number(body.height),scale=Number(body.scale);
      if(!Number.isInteger(width)||width<320||width>2560||!Number.isInteger(height)||height<320||height>4000||![1,2,3].includes(scale)) return json({error:"Viewport or scale settings are outside the allowed range."},400);
      try { return await captureBrowserUsePage(target,width,height,scale,body.fullPage===true,env); }
      catch(error) { return json({error:"Screenshot capture failed.",detail:String(error?.message||error)},502); }
    }

    if (url.pathname === "/capture") {
      if (request.method !== "GET") return json({ error: "Use GET for screenshot capture." }, 405);
      const supplied = request.headers.get("Authorization") || "";
      if (!env.CAPTURE_TOKEN || supplied !== `Bearer ${env.CAPTURE_TOKEN}`) return json({ error: "Unauthorized" }, 401);
      let target;
      try { target = validateTarget(url.searchParams.get("url") || ""); } catch (error) { return json({ error: error.message }, 400); }
      const width = Math.min(2560, Math.max(320, Number(url.searchParams.get("width")) || 390));
      const height = Math.min(4000, Math.max(320, Number(url.searchParams.get("height")) || 844));
      const scale = Math.min(3, Math.max(1, Number(url.searchParams.get("scale")) || 2));
      try { return await captureBrowserUsePage(target, Math.round(width), Math.round(height), scale, url.searchParams.get("fullPage") === "true", env); }
      catch (error) { return json({ error: "Screenshot capture failed.", detail: String(error?.message || error) }, 502); }
    }
    return json({ error: "Not found" }, 404);
  },
};
