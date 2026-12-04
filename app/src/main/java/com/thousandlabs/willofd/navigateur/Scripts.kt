package com.thousandlabs.willofd.navigateur

import com.thousandlabs.willofd.donnees.Reglages
import org.json.JSONArray
import java.security.SecureRandom
import org.json.JSONObject

/**
 * Scripts injectés dans les pages.
 *
 * Le pont avec l'application ne fait que recevoir des signalements : aucune fonction sensible n'est exposée.
 * Son nom et les marqueurs posés dans les pages sont tirés au hasard à chaque lancement, et chaque appel doit
 * présenter un jeton secret : un site ne peut ni reconnaître Will of D à un nom fixe, ni se faire passer pour elle.
 */
object Scripts {
    private val hasard = SecureRandom()
    private fun lettres(n: Int): String {
        val a = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        return String(CharArray(n) { a[hasard.nextInt(a.length)] })
    }

    /** Nom du pont dans les pages, différent à chaque lancement. */
    val pont: String = "_" + lettres(11)
    /** Jeton exigé à chaque appel du garde. Les outils ponctuels (sélection, extraction) reçoivent leur propre jeton. */
    val jeton: String = ByteArray(24).also { hasard.nextBytes(it) }.joinToString("") { "%02x".format(it) }
    /** Jeton à usage unique pour une opération ponctuelle. */
    fun nouveauJeton(): String = ByteArray(24).also { hasard.nextBytes(it) }.joinToString("") { "%02x".format(it) }

    /** Préfixe des marqueurs posés dans les pages. */
    private val marque: String = "_" + lettres(7)

    private fun r(s: String): String = s
        .replace("§P§", JSONObject.quote(pont))
        .replace("§J§", JSONObject.quote(jeton))
        .replace("§X§", marque)

    /** Configuration du garde, recalculée à chaque création de page. */
    fun configGarde(): String = JSONObject()
        .put("fenetres", Reglages.bloquerFenetres)
        .put("calques", Reglages.antiCalques)
        .put("empreinte", Reglages.antiEmpreinte)
        .toString()

    /**
     * Garde exécuté au tout début de chaque document (page et cadres) : fenêtres surgissantes, calques publicitaires
     * invisibles, anti-empreinte, détection des vidéos et des contenus protégés.
     */
    fun garde(): String = r("(function(cfg){$GARDE})(" + configGarde() + ");")

    /** Appel d'une commande du mode « Masquer un élément ». */
    fun selection(commande: String): String = r("if(window.§X§P)window.§X§P.$commande")

    private const val GARDE = """
if(window.§X§)return;try{Object.defineProperty(window,'§X§',{value:1});}catch(e){window.§X§=1;}
cfg=cfg||{};var W=window[§P§];var J=§J§;
try{Object.defineProperty(window,'§X§W',{value:W,writable:false,configurable:false,enumerable:false});}catch(e){}
if(window.WebSocket&&W){var WS=window.WebSocket;var S=function(u,p){var ok=true;
try{ok=W.socket(J,String(new URL(u,location.href).href));}catch(e){}
if(!ok)throw new DOMException('Connexion bloquée','SecurityError');return p===undefined?new WS(u):new WS(u,p);};
S.prototype=WS.prototype;S.CONNECTING=0;S.OPEN=1;S.CLOSING=2;S.CLOSED=3;try{window.WebSocket=S;}catch(e){}}
if(cfg.empreinte){try{
var N=Navigator.prototype;
function fixe(o,k,v){try{Object.defineProperty(o,k,{get:function(){return v;},configurable:true});}catch(e){}}
fixe(N,'hardwareConcurrency',4);fixe(N,'deviceMemory',4);fixe(N,'connection',undefined);
try{delete N.getBattery;}catch(e){}
['RTCPeerConnection','webkitRTCPeerConnection','RTCDataChannel','RTCSessionDescription','RTCIceCandidate','RTCRtpSender','RTCRtpReceiver'].forEach(function(k){
try{delete window[k];}catch(e){}try{if(window[k])window[k]=undefined;}catch(e){}});
if(navigator.mediaDevices&&navigator.mediaDevices.enumerateDevices){navigator.mediaDevices.enumerateDevices=function(){return Promise.resolve([]);};}
}catch(e){}}
function base(h){h=(h||'').toLowerCase();var p=h.split('.');if(p.length<=2)return h;
if(p[p.length-2].length<=3&&p[p.length-1].length==2)return p.slice(-3).join('.');return p.slice(-2).join('.');}
var ici=base(location.hostname);
function autre(u){try{var x=new URL(u,location.href);if(x.protocol!='http:'&&x.protocol!='https:')return true;return base(x.hostname)!=ici;}catch(e){return false;}}
function sig(t,d){try{W&&W.signaler(J,t,String(d||''));}catch(e){}}
if(cfg.fenetres){var ouvrir=window.open;
window.open=function(u){var s=u?String(u):'';if(s&&!autre(s)){return ouvrir.apply(window,arguments);}sig('fenetre',s);
return {closed:true,close:function(){},focus:function(){},blur:function(){},postMessage:function(){},
document:{write:function(){},writeln:function(){},open:function(){},close:function(){}},location:{href:'',replace:function(){},assign:function(){}}};};}
if(cfg.calques){document.addEventListener('click',function(e){
var vw=window.innerWidth,vh=window.innerHeight,n=e.target;
for(var k=0;n&&n.nodeType==1&&n!==document.body&&n!==document.documentElement&&k<6;k++,n=n.parentElement){
var s=getComputedStyle(n);if(s.position!='fixed'&&s.position!='absolute')continue;
var r=n.getBoundingClientRect();if(r.width*r.height<vw*vh*0.3)continue;
var op=parseFloat(s.opacity),bg=s.backgroundColor||'';
var transp=op<0.2||bg=='transparent'||/rgba\([^)]*,\s*0(\.0+)?\)/.test(bg);
var zi=parseInt(s.zIndex)||0;
if(transp&&zi>=100&&!n.querySelector('video,img,canvas,iframe,input,button,textarea')&&!n.innerText.trim()){
e.preventDefault();e.stopImmediatePropagation();n.remove();sig('calque','');return;}}
},true);}
if(navigator.requestMediaKeySystemAccess){var rq=navigator.requestMediaKeySystemAccess.bind(navigator);
navigator.requestMediaKeySystemAccess=function(k,c){sig('drm',k);return rq(k,c);};}
function videos(){try{document.querySelectorAll('video,video source').forEach(function(v){
var u=v.currentSrc||v.src||v.getAttribute('src')||v.getAttribute('data-src')||'';if(!u)return;
if(u.indexOf('blob:')===0){if(!v.§X§B){v.§X§B=1;try{W&&W.media(J,'','flux',location.href,document.title||'');}catch(e){}}return;}
if(u.indexOf('data:')===0||v.§X§U===u)return;v.§X§U=u;
var hq=parseInt(v.getAttribute('size')||v.getAttribute('label')||v.getAttribute('res')||v.getAttribute('data-quality')||v.getAttribute('data-res')||'')||0;
try{W&&W.media(J,new URL(u,location.href).href,hq?'element:'+hq:'element',location.href,document.title||'');}catch(e){}});}catch(e){}
try{if(typeof window.jwplayer==='function'){var jp=window.jwplayer();var pi=jp&&jp.getPlaylistItem&&jp.getPlaylistItem();
(pi&&pi.sources||[]).forEach(function(s){if(!s||!s.file||String(s.file).indexOf('blob:')===0)return;var f=new URL(s.file,location.href).href;if(window.§X§S&&window.§X§S[f])return;
window.§X§S=window.§X§S||{};window.§X§S[f]=1;var hls=s.type==='hls'||/\.m3u8/i.test(f);
try{W&&W.media(J,f,hls?'hls':'element:'+(parseInt(s.label||s.height||'')||0),location.href,document.title||'');}catch(e){}});}}catch(e){}}
var §X§H=function(u,t){try{if(!u||!t||String(t).slice(0,7)!=='#EXTM3U')return;var a=new URL(u,location.href).href;if(a.indexOf('http')!==0)return;
window.§X§S=window.§X§S||{};if(window.§X§S[a])return;window.§X§S[a]=1;W&&W.media(J,a,'hls',location.href,document.title||'');}catch(e){}};
try{var XO=XMLHttpRequest.prototype.open,XS=XMLHttpRequest.prototype.send;
XMLHttpRequest.prototype.open=function(m,u){try{this.§X§R=u;}catch(e){}return XO.apply(this,arguments);};
XMLHttpRequest.prototype.send=function(){var x=this;try{x.addEventListener('load',function(){try{if(x.responseType===''||x.responseType==='text'){var t=x.responseText;if(t&&t.length<500000)§X§H(x.responseURL||x.§X§R,t);}}catch(e){}});}catch(e){}return XS.apply(this,arguments);};}catch(e){}
try{if(window.fetch){var FF=window.fetch;window.fetch=function(){var p=FF.apply(this,arguments);try{p.then(function(r){try{var ct=(r.headers.get('content-type')||'').toLowerCase();var cl=+(r.headers.get('content-length')||0);
if(ct.indexOf('mpegurl')>=0||((ct.indexOf('text/plain')>=0||ct.indexOf('octet-stream')>=0)&&cl>0&&cl<500000)){r.clone().text().then(function(t){§X§H(r.url,t);}).catch(function(){});}}catch(e){}}).catch(function(){});}catch(e){}return p;};}}catch(e){}
document.addEventListener('play',function(){setTimeout(videos,400);},true);
document.addEventListener('loadedmetadata',function(){setTimeout(videos,400);},true);
var tours=0;var iv=setInterval(function(){videos();if(++tours>40)clearInterval(iv);},3000);
"""

    /**
     * Liste les images de la page (planches d'un chapitre), dans l'ordre du document, avec pour chacune
     * toutes ses versions connues (attributs paresseux, srcset, <picture>, lien vers l'image complète) :
     * le téléchargement compare ensuite ces versions et garde la plus grande.
     */
    const val SCAN_PAGES = """(function(){
function abs(u){if(!u)return '';u=String(u).trim();if(!u||u.indexOf('data:')===0||u.indexOf('blob:')===0||/^about:/.test(u))return '';try{return new URL(u,location.href).href;}catch(e){return '';}}
function jeu(ss){if(!ss)return [];return ss.split(/,\s+(?=\S)/).map(function(p){var t=p.trim().split(/\s+/);var d=t[1]||'';var w=parseFloat(d)||0;if(/x$/.test(d))w=w*1000;return {u:t[0],w:w};}).sort(function(a,b){return b.w-a.w;}).map(function(x){return x.u;});}
var IMG=/\.(jpe?g|png|webp|avif|gif|jxl|bmp|heic)(\?|#|$)/i;
function versions(img){var c=[];
['data-full','data-original','data-src-full','data-zoom-src','data-large','data-hi-res','data-src','data-lazy-src','data-url','data-cfsrc','data-lazy','data-echo','data-pagespeed-lazy-src'].forEach(function(a){c.push(img.getAttribute(a));});
jeu(img.getAttribute('srcset')).concat(jeu(img.getAttribute('data-srcset'))).concat(jeu(img.getAttribute('data-lazy-srcset'))).forEach(function(u){c.push(u);});
var pic=img.parentElement&&img.parentElement.tagName=='PICTURE'?img.parentElement:null;
if(pic)pic.querySelectorAll('source').forEach(function(s){jeu(s.getAttribute('srcset')||s.getAttribute('data-srcset')).forEach(function(u){c.push(u);});});
var a=img.closest&&img.closest('a[href]');if(a&&IMG.test(a.getAttribute('href')||''))c.push(a.getAttribute('href'));
c.push(img.currentSrc);c.push(img.src);
var out=[],vu={};c.forEach(function(u){var x=abs(u);if(x&&!vu[x]){vu[x]=1;out.push(x);}});return out;}
function fondDe(el){var e=el;while(e&&e.nodeType==1){var c=getComputedStyle(e).backgroundColor;var m=/rgba?\(([^)]+)\)/.exec(c||'');
if(m){var p=m[1].split(',').map(function(x){return parseFloat(x);});if(p.length<4||p[3]>0.5)return '#'+[p[0],p[1],p[2]].map(function(x){var h=Math.round(x).toString(16);return h.length<2?'0'+h:h;}).join('');}
e=e.parentElement;}return '';}
var sx=window.scrollX||0,sy=window.scrollY||0;
var out=[],vus={};
document.querySelectorAll('img').forEach(function(img){var v=versions(img);if(!v.length)return;
var u=v[0];if(vus[u])return;vus[u]=1;
var r=img.getBoundingClientRect();var paresseuse=!!(img.getAttribute('data-src')||img.getAttribute('data-lazy-src')||img.getAttribute('data-original'));
var cs=getComputedStyle(img);var vis=cs.display!='none'&&cs.visibility!='hidden'&&r.width>0&&r.height>0;
out.push({u:u,v:v.slice(0,12),w:img.naturalWidth||0,h:img.naturalHeight||0,dw:Math.round(r.width),dh:Math.round(r.height),p:paresseuse,
x:Math.round(r.left+sx),y:Math.round(r.top+sy),vis:vis,f:fondDe(img.parentElement)});});
var lp=document.documentElement.clientWidth||window.innerWidth||0;
return JSON.stringify({titre:document.title||'',url:location.href,lp:lp,fond:fondDe(document.body),images:out});})()"""

    /** Déblocage ciblé : clic droit, sélection, calques posés sur les médias, images paresseuses, lecteurs relancés. */
    const val CONTOURNEMENT = """(function(){
var st=document.createElement('style');st.textContent='*{user-select:auto!important;-webkit-user-select:auto!important;-webkit-touch-callout:default!important;}';
(document.head||document.documentElement).appendChild(st);
['contextmenu','selectstart','dragstart','copy'].forEach(function(t){document.addEventListener(t,function(e){e.stopPropagation();},true);});
document.oncontextmenu=null;if(document.body)document.body.oncontextmenu=null;
document.querySelectorAll('div,span,a').forEach(function(n){var s=getComputedStyle(n);
if((s.position=='absolute'||s.position=='fixed')&&parseFloat(s.opacity)<0.1&&n.children.length==0){var r=n.getBoundingClientRect();if(r.width>150&&r.height>150)n.remove();}});
document.querySelectorAll('img').forEach(function(img){var d=img.getAttribute('data-src')||img.getAttribute('data-lazy-src')||img.getAttribute('data-original');
if(d&&(!img.src||img.src.indexOf('data:')===0))img.src=d;try{img.loading='eager';}catch(e){}});
document.querySelectorAll('video').forEach(function(v){try{v.muted=true;var p=v.play();if(p&&p.catch)p.catch(function(){});
setTimeout(function(){try{v.pause();v.muted=false;}catch(e){}},2500);}catch(e){}});
return 'ok';})()"""

    /**
     * Récupère les images depuis la page elle-même (cookies et protections du site compris).
     * Pour chaque planche, toutes ses versions sont essayées et la plus grande (en pixels) est gardée ;
     * la copie de l'image affichée n'est qu'un dernier recours.
     */
    fun extraction(tache: String, versions: List<List<String>>, jetonOp: String): String =
        "(" + r(EXTRACTION) + ")(" + JSONObject.quote(tache) + "," + JSONArray(versions.map { JSONArray(it) }).toString() + "," + JSONObject.quote(jetonOp) + ");"

    private const val EXTRACTION = """function(job,listes,J){var W=window.§X§W||window[§P§];var i=0;
function trouver(l){var im=document.images;for(var k=0;k<im.length;k++){var x=im[k];for(var j=0;j<l.length;j++){var u=l[j];if(x.currentSrc==u||x.src==u||x.getAttribute('data-src')==u)return x;}}return null;}
function toile(k,l){var img=trouver(l);if(img&&img.complete&&img.naturalWidth){try{var cv=document.createElement('canvas');cv.width=img.naturalWidth;cv.height=img.naturalHeight;
cv.getContext('2d').drawImage(img,0,0);var d=cv.toDataURL('image/png');W.image(J,job,k,d.substring(d.indexOf(',')+1),'image/png');return;}catch(e){}}W.imageEchec(J,job,k);}
function mesure(b){if(!window.createImageBitmap)return Promise.resolve({s:0,r:0});return createImageBitmap(b).then(function(bm){var m={s:bm.width*bm.height,r:bm.height?bm.width/bm.height:0};try{bm.close();}catch(e){}return m;},function(){return {s:0,r:0};});}
function essai(l,j,best,ref){if(j>=l.length||j>=8)return Promise.resolve(best);
return fetch(l[j],{credentials:'include'}).then(function(r){if(!r.ok)throw 0;return r.blob();}).then(function(b){if(b.size<800||(b.type&&b.type.indexOf('text')===0))throw 0;
return mesure(b).then(function(m){if(ref===0&&m.r>0)ref=m.r;var memeImage=!(ref>0&&m.r>0&&Math.abs(m.r-ref)/ref>0.2);
if(memeImage&&(!best||m.s>best.s||(m.s==best.s&&b.size>best.b.size)))best={b:b,s:m.s};return essai(l,j+1,best,ref);});}).catch(function(){return essai(l,j+1,best,ref);});}
function suivant(){if(i>=listes.length){W.extractionFinie(J,job);return;}var k=i++;var l=listes[k]||[];
essai(l,0,null,0).then(function(m){if(!m){toile(k,l);suivant();return;}var fr=new FileReader();
fr.onload=function(){var s=String(fr.result);W.image(J,job,k,s.substring(s.indexOf(',')+1),m.b.type||'');suivant();};
fr.onerror=function(){toile(k,l);suivant();};fr.readAsDataURL(m.b);});}
suivant();}"""

    /** Mode « Masquer un élément » : on touche un élément, il est encadré, puis masqué sur tout le site. */
    /** Mode « Masquer un élément », avec un jeton valable pour cette seule sélection. */
    fun selecteur(jetonOp: String): String = r(SELECTEUR_BRUT).replace("§O§", JSONObject.quote(jetonOp))

    private const val SELECTEUR_BRUT = """(function(){
if(window.§X§Q)return;window.§X§Q=true;var W=window.§X§W||window[§P§];var J=§O§;
var box=document.createElement('div');
box.style.cssText='position:absolute;z-index:2147483647;pointer-events:none;border:2px solid #E8B84A;background:rgba(232,184,74,.18);border-radius:3px;';
document.documentElement.appendChild(box);var cur=null;
function esc(s){return window.CSS&&CSS.escape?CSS.escape(s):s;}
function sel(el){var parts=[];var e=el;while(e&&e.nodeType==1&&e!==document.body&&parts.length<4){
if(e.id&&!/\d{3,}/.test(e.id)){parts.unshift('#'+esc(e.id));break;}
var p=e.tagName.toLowerCase();var cls=Array.prototype.filter.call(e.classList,function(c){return !/\d{3,}/.test(c)&&c.length<40;}).slice(0,2);
if(cls.length)p+='.'+cls.map(esc).join('.');parts.unshift(p);e=e.parentElement;}return parts.join(' > ');}
function show(el){cur=el;var r=el.getBoundingClientRect();box.style.left=(r.left+window.scrollX)+'px';box.style.top=(r.top+window.scrollY)+'px';
box.style.width=r.width+'px';box.style.height=r.height+'px';var s=sel(el);var n=0;try{n=document.querySelectorAll(s).length;}catch(x){}
W.choisi(J,s,(el.innerText||el.tagName).slice(0,80),n);}
var H=function(e){e.preventDefault();e.stopPropagation();show(e.target);};
document.addEventListener('click',H,true);
window.§X§P={parent:function(){if(cur&&cur.parentElement&&cur.parentElement!==document.body&&cur.parentElement!==document.documentElement)show(cur.parentElement);},
stop:function(){document.removeEventListener('click',H,true);box.remove();window.§X§Q=false;},
hide:function(s){try{document.querySelectorAll(s).forEach(function(x){x.style.setProperty('display','none','important');});}catch(x){}}};
})();"""

    fun cssMasquage(css: String): String =
        r("(function(){var s=document.getElementById('§X§c');if(!s){s=document.createElement('style');s.id='§X§c';") +
            "(document.head||document.documentElement).appendChild(s);}s.textContent=" + JSONObject.quote(css) + ";})();"
}
