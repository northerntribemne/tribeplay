package kb.core

/**
 * Tribe Play za televizore bez naše aplikacije (Hisense VIDAA i sl.): http://<server>:8696/tv
 * Jedna stranica, upravljanje daljinskim (strelice / OK / Nazad). Namjerno ES5 + flex — stari TV browseri.
 * Fokus se pokazuje SAMO narandžastim okvirom (bez uvećavanja i animacija — to pravi „skakanje").
 */
internal val TV_PAGE = """<!doctype html>
<html lang="sr"><head><meta charset="utf-8">
<meta name="viewport" content="width=1920">
<title>Tribe Play — {{NAME}}</title>
<style>
html{font-size:calc(100vw / 192)}
*{box-sizing:border-box;margin:0;padding:0;scrollbar-width:none;-ms-overflow-style:none}
*::-webkit-scrollbar{width:0;height:0;display:none}
html{overflow:hidden;width:100%;height:100%;background:#0D0F14}
body{background:#0D0F14;color:#ECEFF4;font-family:Roboto,"Segoe UI",Arial,sans-serif;overflow:hidden;width:100%;height:100%}
.f{outline:none}
.f.on{box-shadow:0 0 0 .35rem #F4A940}
#top{position:fixed;left:0;right:0;top:0;height:9rem;display:flex;align-items:center;padding:0 6rem;z-index:5;
 background:linear-gradient(#0D0F14 30%,rgba(13,15,20,0))}
#logo{font-size:3rem;font-weight:700;margin-right:5rem}#logo b{color:#F4A940}
.tab{font-size:2.2rem;color:#A3ABBA;padding:1rem 2.2rem;border-radius:.8rem;margin-right:1rem;font-weight:600}
.tab.sel{color:#ECEFF4;background:#1E232E}
#srv{margin-left:auto;font-size:1.9rem;color:#A3ABBA;padding:1rem 2rem;border-radius:.8rem;background:#171B24}
#main{position:absolute;left:0;right:0;top:0;bottom:0;overflow:hidden}
#hero{height:56rem;position:relative}
#hero .bg{position:absolute;inset:0;left:0;right:0;top:0;bottom:0;background-size:cover;background-position:center top}
#hero .sh{position:absolute;left:0;right:0;top:0;bottom:0;background:linear-gradient(90deg,#0D0F14 25%,rgba(13,15,20,.55) 60%,rgba(13,15,20,.1)),linear-gradient(0deg,#0D0F14 3%,rgba(13,15,20,0) 45%)}
#hero .tx{position:absolute;left:6rem;bottom:6rem;width:80rem}
#hero h1{font-size:5.4rem;line-height:1.1;margin-bottom:1.6rem}
.meta{font-size:2rem;color:#A3ABBA;margin-bottom:1.6rem}.meta .r{color:#F4A940;font-weight:700}
.ov{font-size:2rem;line-height:1.5;color:#C9CFDA;max-height:15rem;overflow:hidden}
.rowt{font-size:2.4rem;font-weight:600;margin:0 6rem 1.4rem}
.row{overflow:hidden;padding:.6rem 6rem 3.4rem;white-space:nowrap}
.row .in{display:inline-block;white-space:nowrap}
.card{display:inline-block;vertical-align:top;width:22rem;margin-right:2.2rem;border-radius:1rem;white-space:normal}
.card .p{width:22rem;height:33rem;border-radius:1rem;background:#1E232E center/cover no-repeat;position:relative;overflow:hidden}
.card.w{width:38rem}.card.w .p{width:38rem;height:21.4rem}
.card .pt{position:absolute;left:0;right:0;bottom:0;padding:1.4rem;font-size:2rem;font-weight:600;background:linear-gradient(0deg,rgba(0,0,0,.85),rgba(0,0,0,0))}
.card .pr{position:absolute;left:0;bottom:0;height:.6rem;background:#F4A940}
.card .ok{position:absolute;right:1rem;top:1rem;background:#4CC38A;color:#0D0F14;border-radius:50%;width:3.2rem;height:3.2rem;text-align:center;line-height:3.2rem;font-size:2rem;font-weight:700}
.card .ct{font-size:1.9rem;margin-top:1rem;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;color:#C9CFDA}
.card .cs{font-size:1.6rem;color:#6B7385;margin-top:.3rem;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.grid{padding:11rem 6rem 6rem;display:flex;flex-wrap:wrap}
.grid .card{margin:0 2.4rem 3.6rem 0;width:26rem}.grid .card .p{width:26rem;height:39rem}
.grid .card:nth-child(6n){margin-right:0}
.page{position:absolute;left:0;right:0;top:0;bottom:0;overflow:hidden;background:#0D0F14;z-index:8}
.dt{position:relative;min-height:100vh}
.dt .bg{position:absolute;left:0;right:0;top:0;height:70rem;background-size:cover;background-position:center top}
.dt .sh{position:absolute;left:0;right:0;top:0;height:70.5rem;background:linear-gradient(90deg,#0D0F14 30%,rgba(13,15,20,.5) 65%,rgba(13,15,20,.15)),linear-gradient(0deg,#0D0F14 2%,rgba(13,15,20,0) 50%)}
.dt .tx{position:relative;padding:13rem 6rem 4rem;width:100rem}
.dt h1{font-size:5.6rem;line-height:1.1;margin-bottom:1.6rem}
.dt .ov{max-height:16rem;margin-bottom:3rem;font-size:2.1rem;width:90rem}
.dt .ppl{font-size:1.8rem;color:#A3ABBA;margin-bottom:3rem}
.btn{display:inline-block;font-size:2.2rem;font-weight:600;padding:1.4rem 3rem;border-radius:1rem;background:#1E232E;margin-right:1.6rem;white-space:nowrap}
.btn.pri{background:#F4A940;color:#1C1307}
.seasons{position:relative;padding:0 6rem 2rem;white-space:nowrap}
.seasons .btn{font-size:1.9rem;padding:1rem 2.4rem}.seasons .btn.sel{background:#F4A94033;color:#F4A940}
.eps{position:relative;padding:0 6rem 8rem}
.ep{display:flex;align-items:center;background:#171B24;border-radius:1.2rem;padding:1.4rem;margin-bottom:1.4rem;width:150rem}
.ep .st{width:28rem;height:15.8rem;border-radius:.8rem;background:#1E232E center/cover no-repeat;flex:none;position:relative;overflow:hidden}
.ep .et{margin-left:2.6rem;flex:1;min-width:0}
.ep .et b{font-size:2.2rem;display:block;margin-bottom:.6rem}
.ep .et span{font-size:1.7rem;color:#A3ABBA;display:block;max-height:5.2rem;overflow:hidden;line-height:1.5}
.ep .em{font-size:1.6rem;color:#6B7385;margin-bottom:.6rem}
#search{margin:12rem 6rem 3rem;font-size:3rem;padding:2rem 3rem;width:90rem;border-radius:1.2rem;border:0;background:#1E232E;color:#ECEFF4;font-family:inherit}
.empty{font-size:2.2rem;color:#6B7385;padding:0 6rem}
#player{position:fixed;left:0;right:0;top:0;bottom:0;background:#000;z-index:20;display:none;overflow:hidden}
#player video{width:100%;height:100%;background:#000;object-fit:contain;transform-origin:50% 50%}
#pov{position:absolute;left:0;right:0;bottom:0;padding:6rem 6rem 5rem;background:linear-gradient(0deg,rgba(0,0,0,.9),rgba(0,0,0,0));transition:opacity .25s}
#pov.hide{opacity:0}
#psubs{position:absolute;z-index:3;left:4%;right:4%;bottom:7%;text-align:center;pointer-events:none;line-height:1.3;transition:bottom .2s}
#psubs.up{bottom:30%}
#psubs span{display:inline;padding:.1em .35em;-webkit-box-decoration-break:clone;box-decoration-break:clone;border-radius:.2em}
video::cue{color:transparent;background:transparent}
#ptitle{font-size:3.4rem;font-weight:700;margin-bottom:2rem}
#pbar{height:.8rem;background:rgba(255,255,255,.2);border-radius:.4rem;position:relative}
#pbar i{position:absolute;left:0;top:0;bottom:0;background:#F4A940;border-radius:.4rem}
#pbar s{position:absolute;left:0;top:0;bottom:0;background:rgba(255,255,255,.25);border-radius:.4rem}
#ptime{display:flex;justify-content:space-between;font-size:2rem;color:#C9CFDA;margin-top:1.2rem}
#phint{font-size:1.7rem;color:#8A93A6;margin-top:2rem}
#ptoast{position:absolute;top:6rem;right:6rem;background:rgba(23,27,36,.92);padding:1.6rem 2.6rem;border-radius:1rem;font-size:2.2rem;display:none}
#pspin{position:absolute;left:50%;top:50%;width:8rem;height:8rem;margin:-4rem;border:.7rem solid rgba(255,255,255,.2);border-top-color:#F4A940;border-radius:50%;animation:sp 1s linear infinite;display:none}
@keyframes sp{to{transform:rotate(360deg)}}
#perr{position:absolute;left:50%;top:50%;transform:translate(-50%,-50%);width:110rem;text-align:center;font-size:2.6rem;line-height:1.5;display:none;background:#171B24;padding:4rem;border-radius:1.6rem}
body.mouse{overflow-y:auto}
body.mouse #main{position:relative;overflow:visible;min-height:100vh}
body.mouse .page{position:absolute;min-height:100vh;overflow:visible}
body.mouse ::-webkit-scrollbar{display:none}
.f{cursor:pointer}
.rw{position:relative}
.arr{display:none;position:absolute;top:.6rem;width:6rem;height:33rem;z-index:3;font-size:6rem;line-height:33rem;text-align:center;color:#fff;cursor:pointer;
 background:linear-gradient(90deg,rgba(13,15,20,.95),rgba(13,15,20,0))}
.arr.rt{right:0;background:linear-gradient(270deg,rgba(13,15,20,.95),rgba(13,15,20,0))}.arr.lt{left:0}
.rw.wide .arr{height:21.4rem;line-height:21.4rem}
body.mouse .arr{display:block}
.arr:hover{color:#F4A940}
#upz,#totop{display:none;position:fixed;z-index:9;color:#fff;cursor:pointer;text-align:center}
#upz{left:0;right:0;top:9rem;height:6rem;line-height:6rem;font-size:4rem;background:linear-gradient(rgba(13,15,20,.92),rgba(13,15,20,0))}
#totop{right:4rem;bottom:4rem;font-size:2.4rem;font-weight:600;padding:1.6rem 3rem;border-radius:1rem;background:rgba(30,35,46,.95);box-shadow:0 .4rem 2rem rgba(0,0,0,.6)}
#upz:hover{color:#F4A940}#totop:hover{background:#F4A940;color:#1C1307}
body.mouse.down #upz,body.mouse.down #totop{display:block}
#pctl{display:none;margin-top:2.4rem;white-space:nowrap;overflow:hidden}
body.mouse #pctl{display:block}body.mouse #phint{display:none}
.pb{display:inline-block;font-size:2.4rem;font-weight:600;padding:1.2rem 2.6rem;border-radius:1rem;background:rgba(30,35,46,.9);margin-right:1.4rem;cursor:pointer}
.pb:hover{background:#F4A940;color:#1C1307}
#pbar{cursor:pointer;padding:0}
.bk{display:none;position:absolute;left:6rem;top:3rem;z-index:4}
body.mouse .bk{display:inline-block}
#perr small{display:block;font-size:2rem;color:#A3ABBA;margin-top:1.6rem}
</style></head><body>
<div id="boot" style="position:fixed;left:0;top:0;right:0;bottom:0;background:#0D0F14;color:#ECEFF4;font:32px Arial,sans-serif;padding:80px;z-index:99">Tribe Play se učitava…<div id="bootErr" style="color:#E5655B;font-size:24px;margin-top:30px;white-space:pre-wrap"></div></div>
<script>
// greške prikaži na ekranu i pošalji serveru (stari TV browseri — da vidimo šta ne podržavaju)
function tpLog(m){try{var x=new XMLHttpRequest();x.open('POST','/api/clientlog');x.send(String(m))}catch(e){}}
window.onerror=function(msg,src,line,col){var t=msg+' @'+line+':'+col;var b=document.getElementById('bootErr');if(b)b.textContent+=t+' | ';tpLog('ERR '+t);};
tpLog('start '+navigator.userAgent+' '+window.innerWidth+'x'+window.innerHeight);
if(!Element.prototype.matches)Element.prototype.matches=Element.prototype.webkitMatchesSelector||Element.prototype.msMatchesSelector;
if(!Element.prototype.closest)Element.prototype.closest=function(s){var e=this;while(e&&e.nodeType==1){if(e.matches(s))return e;e=e.parentNode}return null};
</script>
<div id="main"></div>
<div id="upz">▲</div><div id="totop">▲ Na vrh</div>
<div id="top"><div id="logo">Tribe <b>Play</b></div>
<div class="tab f" data-tab="home">Početna</div><div class="tab f" data-tab="movies">Filmovi</div>
<div class="tab f" data-tab="shows">Serije</div><div class="tab f" data-tab="search">Pretraga</div>
<div id="srv" class="f">{{NAME}} ▾</div></div>
<div id="detail" class="page" style="display:none"></div>
<div id="player"><video id="vid" preload="auto"></video><div id="psubs"></div><div id="pspin"></div>
<div id="ptoast"></div><div id="perr"></div>
<div id="pov"><div id="ptitle"></div><div id="pbar"><s></s><i></i></div>
<div id="ptime"><span id="pcur">0:00</span><span id="pdur">0:00</span></div>
<div id="pctl"><span class="pb" data-a="pp">❚❚ / ▶</span><span class="pb" data-a="snd" id="psnd">Zvuk</span><span class="pb" data-a="sub">Titlovi</span><span class="pb" data-a="sc" id="psc">Boja titla</span><span class="pb" data-a="sb" id="psb">Pozadina</span><span class="pb" data-a="sz" id="psz">Veličina</span><span class="pb" data-a="fit" id="pfit">Slika: Original</span></div><div id="phint">OK pauza · ◀ ▶ premotavanje · ▲ titlovi · ▼ režim slike · 1/crveni boja · 2/zeleni pozadina · 3/žuti veličina titla · 4/plavi zvuk · Nazad izlaz</div></div></div>
<script>
var tab='home',cur=null,cache={},layer='main',home=null,searchT=null;
function q(s,r){return (r||document).querySelector(s)}
function qa(s,r){return Array.prototype.slice.call((r||document).querySelectorAll(s))}
function esc(t){return String(t==null?'':t).replace(/[&<>"]/g,function(c){return {'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]})}
function get(u,cb){var x=new XMLHttpRequest();x.open('GET',u);x.onload=function(){try{cb(JSON.parse(x.responseText))}catch(e){cb(null)}};x.onerror=function(){cb(null)};x.send()}
function post(u,o){var x=new XMLHttpRequest();x.open('POST',u);x.setRequestHeader('Content-Type','application/json');x.send(JSON.stringify(o))}
function fmt(ms){var s=Math.floor(ms/1000),h=Math.floor(s/3600),m=Math.floor(s%3600/60),x=s%60;return (h?h+':'+(m<10?'0':''):'')+m+':'+(x<10?'0':'')+x}

// ---------- fokus i kretanje daljinskim ----------
function layerRoot(){return layer=='player'?null:layer=='detail'?q('#detail'):document.body}
function focusables(){var r=layerRoot();if(!r)return [];return qa('.f',r).filter(function(e){
 if(layer=='main'&&e.closest&&e.closest('#detail'))return false;return e.offsetWidth>0||e.offsetHeight>0})}
function setFocus(e,noScroll){if(!e)return;if(cur)cur.classList.remove('on');cur=e;e.classList.add('on');
 if(e.tagName=='INPUT')e.focus();else if(document.activeElement&&document.activeElement.tagName=='INPUT')document.activeElement.blur();
 if(!noScroll)reveal(e);if(e.onfocus2)e.onfocus2()}
function reveal(e){
 var row=e.closest('.row');if(row){var rr=row.getBoundingClientRect(),er=e.getBoundingClientRect(),pad=60;
  if(er.left<rr.left+pad)row.scrollLeft-= (rr.left+pad-er.left);else if(er.right>rr.right-pad)row.scrollLeft+=(er.right-(rr.right-pad))}
 var sc=layer=='detail'?q('#detail'):q('#main');if(e.closest('#top'))return;
 var h=window.innerHeight,r=e.getBoundingClientRect(),topPad=layer=='detail'?h*0.12:h*0.2;
 if(e.closest('#hero')){sc.scrollTop=0;return}
 if(r.top<topPad)sc.scrollTop-= (topPad-r.top);else if(r.bottom>h-h*0.06)sc.scrollTop+=(r.bottom-(h-h*0.06))}
function move(dir){var all=focusables();if(!cur||all.indexOf(cur)<0){setFocus(all[0]);return}
 var a=cur.getBoundingClientRect(),ax=a.left+a.width/2,ay=a.top+a.height/2,best=null,bd=1e9;
 all.forEach(function(e){if(e==cur)return;var b=e.getBoundingClientRect(),bx=b.left+b.width/2,by=b.top+b.height/2,d;
  if(dir=='l'||dir=='r'){if(dir=='l'?bx>=ax-2:bx<=ax+2)return;var ov=Math.min(a.bottom,b.bottom)-Math.max(a.top,b.top);if(ov<=0)return;d=Math.abs(bx-ax)}
  else{if(dir=='u'?by>=ay-2:by<=ay+2)return;var dy=Math.abs(by-ay),dx=Math.abs(bx-ax);
   var ox=Math.min(a.right,b.right)-Math.max(a.left,b.left);d=dy*3+(ox>0?0:dx)+(e.dataset.last?-50:0)}
  if(d<bd){bd=d;best=e}});
 if(!best&&(dir=='u')&&layer=='main'&&!cur.closest('#top'))best=q('.tab.sel');
 if(best){if(cur.closest('.row')&&best.closest('.row')!=cur.closest('.row')){qa('.f',cur.closest('.row')).forEach(function(x){delete x.dataset.last});cur.dataset.last=1}
  if(best.closest('#top')&&!cur.closest('#top')&&!(dir=='l'||dir=='r'))best=q('.tab.sel');
  setFocus(best)}}
document.addEventListener('keydown',function(ev){var k=ev.keyCode;
 if(layer=='player'){playerKey(ev);return}
 var inInput=cur&&cur.tagName=='INPUT';
 if(k==37&&!(inInput&&cur.selectionStart>0)){move('l');ev.preventDefault()}
 else if(k==39&&!(inInput&&cur.selectionStart<cur.value.length)){move('r');ev.preventDefault()}
 else if(k==38){move('u');ev.preventDefault()}else if(k==40){move('d');ev.preventDefault()}
 else if(k==13){if(cur&&cur.onok){cur.onok();ev.preventDefault()}}
 else if(isBack(k,ev)&&!inInput){back();ev.preventDefault()}
 else if(isBack(k,ev)&&inInput&&!cur.value){back();ev.preventDefault()}},true);
function isBack(k,ev){return k==8||k==27||k==461||k==10009||k==166||k==4||ev.key=='GoBack'||ev.key=='BrowserBack'}
function back(){goBack()}
function goBack(){if(layer!='main'){history.back();return}if(tab!='home')showTab('home')}
window.onpopstate=function(){if(layer=='player')closePlayer();else if(layer=='detail')closeDetail()};

// ---------- kartice ----------
function card(c,wide){var d=document.createElement('div');d.className='card f'+(wide?' w':'');
 var img=wide?(c.backdrop||c.poster):(c.poster||c.backdrop);
 d.innerHTML='<div class="p"'+(img?' style="background-image:url('+img+')"':'')+'>'+(img?'':'<div class="pt">'+esc(c.title)+'</div>')+
  (c.progress?'<div class="pr" style="width:'+Math.round(c.progress*100)+'%"></div>':'')+(c.watched?'<div class="ok">✓</div>':'')+'</div>'+
  '<div class="ct">'+esc(c.title)+'</div><div class="cs">'+esc(c.subtitle||[c.year,c.rating?('★ '+c.rating.toFixed(1)):''].filter(Boolean).join(' · '))+'</div>';
 d.onok=function(){openCard(c)};d.onfocus2=function(){heroOf(c)};return d}
function row(title,list,wide){if(!list||!list.length)return null;var w=document.createElement('div');
 w.innerHTML='<div class="rowt">'+esc(title)+'</div><div class="rw'+(wide?' wide':'')+'"><div class="arr lt">‹</div><div class="row"><div class="in"></div></div><div class="arr rt">›</div></div>';
 var rr=q('.row',w);q('.arr.lt',w).onclick=function(){rr.scrollLeft-=rr.clientWidth*0.8};q('.arr.rt',w).onclick=function(){rr.scrollLeft+=rr.clientWidth*0.8};
 var inr=q('.in',w);list.forEach(function(c){inr.appendChild(card(c,wide))});return w}
function heroOf(c){var h=q('#hero');if(!h)return;var bg=c.backdrop||c.poster;q('.bg',h).style.backgroundImage=bg?'url('+bg+')':'none';
 q('h1',h).textContent=c.type=='episode'&&c.subtitle?c.title:c.title;
 q('.meta',h).innerHTML=[c.year,c.rating?'<span class="r">★ '+c.rating.toFixed(1)+'</span>':'',(c.genres||[]).slice(0,3).join(', '),c.subtitle&&c.type=='episode'?esc(c.subtitle):''].filter(Boolean).join(' &nbsp;·&nbsp; ');
 q('.ov',h).textContent=c.overview||''}
function openCard(c){if(c.type=='movie')openMovie(c.id);else if(c.type=='show')openShow(c.id);else if(c.type=='episode')playEpisode(c.id,c.title+(c.subtitle?' — '+c.subtitle:''))}

// ---------- ekrani ----------
function showTab(t,keepFocus){tab=t;qa('.tab').forEach(function(e){e.classList.toggle('sel',e.dataset.tab==t)});
 var m=q('#main');m.scrollTop=0;sTo(0);m.innerHTML='';
 if(t=='home')renderHome();else if(t=='movies')renderGrid('/api/movies','Filmovi');else if(t=='shows')renderGrid('/api/shows','Serije');else renderSearch();
 if(!keepFocus)setTimeout(function(){var f=q('#main .f');if(f&&t!='search')setFocus(f);else if(t=='search')setFocus(q('#search'))},30)}
function renderHome(){var m=q('#main');
 m.innerHTML='<div id="hero"><div class="bg"></div><div class="sh"></div><div class="tx"><h1></h1><div class="meta"></div><div class="ov"></div></div></div><div id="rows"></div>';
 get('/api/home',function(h){if(!h){q('#rows').innerHTML='<div class="empty">Server nedostupan.</div>';return}home=h;var r=q('#rows');
  (function(){var L=[row('Nastavi gledanje',h.continueWatching,true)],S=h.sections||[];if(!S.length){L.push(row('Moji omiljeni',h.favorites),row('Nedavno dodati filmovi',h.recentMovies),row('Nedavno dodate serije',h.recentShows))}else{S.forEach(function(x){if(x.key=='new')L.push(row(x.title,x.items))});L.push(row('Moji omiljeni',h.favorites));S.forEach(function(x){if(x.key!='new')L.push(row(x.title,x.items))})}return L})()
   .forEach(function(x){if(x)r.appendChild(x)});
  var first=h.continueWatching[0]||h.recentMovies[0]||h.recentShows[0];if(first)heroOf(first);
  if(tab=='home'&&layer=='main'&&(!cur||!document.body.contains(cur)||cur.closest('#top')==null)){var f=q('#rows .f');if(f)setFocus(f)}
  else if(!cur){var f2=q('#rows .f');if(f2)setFocus(f2)}})}
function renderGrid(u,title){var m=q('#main');m.innerHTML='<div class="grid" id="grid"></div>';
 var go=function(list){var g=q('#grid');if(!list||!list.length){g.innerHTML='<div class="empty">Nema naslova.</div>';return}
  list.sort(function(a,b){return (b.added||0)-(a.added||0)});list.forEach(function(c){g.appendChild(card(c))});
  if(layer=='main'&&(!cur||!cur.closest('#top')))setFocus(q('#grid .f'))};
 if(cache[u])go(cache[u].slice());get(u,function(l){cache[u]=l;if(!q('#grid')||q('#grid').childNodes.length&&cache[u])return;go(l?l.slice():null)})}
function renderSearch(){var m=q('#main');m.innerHTML='<input id="search" class="f" placeholder="Traži film ili seriju…"><div class="grid" id="grid" style="padding-top:0"></div>';
 var s=q('#search');s.oninput=function(){clearTimeout(searchT);searchT=setTimeout(function(){
  get('/api/search?q='+encodeURIComponent(s.value),function(l){var g=q('#grid');g.innerHTML='';(l||[]).forEach(function(c){g.appendChild(card(c))});
   if(s.value&&(!l||!l.length))g.innerHTML='<div class="empty" style="padding:0">Ništa nije pronađeno.</div>'})},350)};
 s.onok=function(){s.focus()}}
// ručno dodati serveri (IP adresa) — za slučaj da ih automatsko traženje ne nađe; pamte se u browser-u
function savedSrv(){try{return JSON.parse(localStorage.getItem('tpServers')||'[]')}catch(e){return[]}}
function saveSrv(l){try{localStorage.setItem('tpServers',JSON.stringify(l))}catch(e){}}
q('#srv').onok=function(){openDetail('<div class="tx"><h1>Serveri</h1><div class="meta">Tribe Play serveri na kućnoj mreži</div><div id="srvs" style="margin-top:3rem"><div class="meta">Tražim…</div></div></div>',null);
 function addBtn(b,label,pri,fn){var x=btn(label,pri,fn);x.style.display='block';x.style.marginBottom='1.6rem';x.style.width='70rem';b.appendChild(x);return x}
 function draw(l){var b=q('#srvs');if(!b)return;b.innerHTML='';var have={};
  (l||[]).forEach(function(p){have[p.ip]=1;addBtn(b,(p.self?'✓ ':'')+p.name+'  ·  '+p.ip,!!p.self,function(){if(p.self)goBack();else location.href='http://'+p.ip+':'+p.port+'/tv'})});
  var sv=savedSrv();sv.forEach(function(ip){if(have[ip])return;
   var x=addBtn(b,ip+'  ·  ručno dodat',false,function(){location.href='http://'+ip+':8696/tv'});
   var d=document.createElement('div');d.className='btn f';d.textContent='✕';d.style.cssText='display:inline-block;margin:0 0 1.6rem 1rem;vertical-align:top';
   d.onok=function(){saveSrv(savedSrv().filter(function(z){return z!=ip}));draw(l)};x.style.display='inline-block';x.style.width='62rem';b.insertBefore(d,x.nextSibling)});
  var wrap=document.createElement('div');wrap.style.marginTop='2rem';
  wrap.innerHTML='<div class="meta" style="margin-bottom:1rem">Ne vidiš server? Upiši njegovu IP adresu (npr. 192.168.1.8):</div>';
  var inp=document.createElement('input');inp.className='f';inp.id='srvip';inp.placeholder='192.168.1.x';inp.style.cssText='font-size:3rem;padding:1.4rem 2.4rem;width:40rem;border-radius:1.2rem;border:0;background:#1E232E;color:#ECEFF4;font-family:inherit;margin-right:1.4rem;vertical-align:middle';
  function add(){var ip=inp.value.replace(/\s/g,'');if(!/^\d{1,3}(\.\d{1,3}){3}$/.test(ip))return;var l2=savedSrv();if(l2.indexOf(ip)<0)l2.push(ip);saveSrv(l2);location.href='http://'+ip+':8696/tv'}
  inp.onok=function(){inp.focus()};inp.onkeydown=function(e){if(e.keyCode==13)add()};
  var ab=btn('Dodaj',true,add);ab.style.verticalAlign='middle';wrap.appendChild(inp);wrap.appendChild(ab);b.appendChild(wrap);setFocus(q('#srvs .f'))}
 get('/api/peers',draw)};
qa('.tab').forEach(function(t){t.onok=function(){showTab(t.dataset.tab)};t.onfocus2=function(){if(tab!=t.dataset.tab)showTab(t.dataset.tab,true)}});

// ---------- detalji ----------
function openDetail(html,bg){var d=q('#detail');d.innerHTML='<div class="dt"><div class="bg"'+(bg?' style="background-image:url('+bg+')"':'')+'></div><div class="sh"></div>'+html+'</div>';
 var wasDetail=layer=='detail';d.style.display='block';d.scrollTop=0;if(!wasDetail){window._prevFocus=cur;history.pushState({l:'detail'},'');
  if(mouse){window._mainY=sTop();q('#main').style.display='none'}}sTo(0);layer='detail';
 var bk=btn('‹ Nazad',false,goBack);bk.classList.add('bk');q('#detail .dt').appendChild(bk);setFocus(q('#detail .f'))}
function closeDetail(){q('#detail').style.display='none';q('#detail').innerHTML='';layer='main';
 if(mouse){q('#main').style.display='';sTo(window._mainY||0)}var p=window._prevFocus;
 if(p&&document.body.contains(p))setFocus(p,true);else{var f=q('#main .f');if(f)setFocus(f)}
 if(tab=='home')renderHomeSoft()}
function renderHomeSoft(){get('/api/home',function(h){if(!h||!q('#rows'))return;home=h})}
function metaLine(o){return [o.year,o.runtime?(Math.floor(o.runtime/60)?Math.floor(o.runtime/60)+' h ':'')+(o.runtime%60)+' min':'',o.rating?'<span class="r">★ '+o.rating.toFixed(1)+'</span>':'',o.imdb?'<span class="r">IMDb '+o.imdb.toFixed(1)+'</span>':'',(o.genres||[]).slice(0,3).join(', ')].filter(Boolean).join(' &nbsp;·&nbsp; ')}
function btn(label,pri,fn){var b=document.createElement('div');b.className='btn f'+(pri?' pri':'');b.textContent=label;b.onok=fn;return b}
function warmSubs(kind,id){get('/api/embsubs/'+kind+'/'+id,function(l){if(l&&l.length){var x=new XMLHttpRequest();x.open('GET',l[0].url);x.send()}})}
// dugme „Zvuk: …" na stranici naslova, samo kad fajl ima više zvukova (za daljinske bez brojeva i boja)
function sndBtn(box,kind,id){get('/api/audio/'+kind+'/'+id,function(l){if(!l||l.length<2||!document.body.contains(box))return;
 var i=sndCur(l),b=btn('Zvuk: '+l[i].label,false,function(){i=(i+1)%l.length;b.textContent='Zvuk: '+l[i].label;post('/api/audio/'+kind+'/'+id+'?sel='+l[i].sel,{})});box.appendChild(b)})}
function sndCur(l){for(var i=0;i<l.length;i++)if(l[i].current)return i;return 0}
function openMovie(id){window._reopen=function(){openMovie(id)};warmSubs('movie',id);get('/api/movies/'+id,function(m){if(!m)return;
 openDetail('<div class="tx"><h1>'+esc(m.title)+'</h1><div class="meta">'+metaLine(m)+'</div><div class="ov">'+esc(m.overview||'')+'</div>'+
  (m.director||m.cast.length?'<div class="ppl">'+(m.director?'Režija: '+esc(m.director)+'<br>':'')+(m.cast.length?'Uloge: '+esc(m.cast.slice(0,6).join(', ')):'')+'</div>':'')+'<div id="btns"></div></div>',m.backdrop||m.poster);
 var b=q('#btns'),resume=m.positionMs>30000&&!m.watched,key='m:'+m.id;
 b.appendChild(btn(resume?'▶  Nastavi od '+fmt(m.positionMs):'▶  Pusti',true,function(){play(m.streamUrl,m.title,key,resume?m.positionMs:0,m.subtitles)}));
 if(resume)b.appendChild(btn('Od početka',false,function(){play(m.streamUrl,m.title,key,0,m.subtitles)}));
 var w=btn(m.watched?'✓ Odgledano':'Označi kao odgledano',false,function(){m.watched=!m.watched;post('/api/watched',{key:key,watched:m.watched});w.textContent=m.watched?'✓ Odgledano':'Označi kao odgledano'});
 b.appendChild(w);sndBtn(b,'movie',m.id);setFocus(q('#btns .f'))})}
function openShow(id,keepSeason){window._reopen=function(){openShow(id,window._season)};get('/api/shows/'+id,function(s){if(!s)return;
 openDetail('<div class="tx" style="padding-bottom:3rem"><h1>'+esc(s.title)+'</h1><div class="meta">'+metaLine(s)+'</div><div class="ov" style="margin-bottom:3rem">'+esc(s.overview||'')+'</div><div id="btns"></div></div><div class="seasons" id="seas"></div><div class="eps" id="eps"></div>',s.backdrop||s.poster);
 var nu=s.nextUp,b=q('#btns');if(nu)warmSubs('episode',nu.id);
 if(nu)b.appendChild(btn('▶  '+(nu.positionMs>30000?'Nastavi ':'Pusti ')+'S'+nu.season+' E'+nu.episode,true,function(){playEp(s,nu)}));
 var se0=nu||(s.seasons[0]&&s.seasons[0].episodes[0]);if(se0)sndBtn(b,'episode',se0.id);
 var sea=q('#seas'),pick=keepSeason!=null?keepSeason:(nu?nu.season:(s.seasons[0]&&s.seasons[0].number));
 function showSeason(n){window._season=n;qa('.btn',sea).forEach(function(x){x.classList.toggle('sel',x.dataset.n==n)});var box=q('#eps');box.innerHTML='';
  s.seasons.forEach(function(se){if(se.number!=n)return;se.episodes.forEach(function(e){var d=document.createElement('div');d.className='ep f';
   var pr=e.durationMs?e.positionMs/e.durationMs:0;
   d.innerHTML='<div class="st"'+(e.still?' style="background-image:url('+e.still+')"':'')+'>'+(pr>0.02&&!e.watched?'<div style="position:absolute;bottom:0;left:0;height:.6rem;background:#F4A940;width:'+Math.round(pr*100)+'%"></div>':'')+(e.watched?'<div style="position:absolute;right:1rem;top:1rem;background:#4CC38A;color:#0D0F14;border-radius:50%;width:3rem;height:3rem;text-align:center;line-height:3rem;font-weight:700">✓</div>':'')+'</div>'+
    '<div class="et"><div class="em">Epizoda '+e.episode+(e.runtime?' · '+e.runtime+' min':'')+(e.airDate?' · '+e.airDate.slice(0,4):'')+'</div><b>'+esc(e.title||('Epizoda '+e.episode))+'</b><span>'+esc(e.overview||'')+'</span></div>';
   d.onok=function(){playEp(s,e)};box.appendChild(d)})})}
 s.seasons.forEach(function(se){var x=btn(se.number==0?'Specijali':'Sezona '+se.number,false,function(){showSeason(se.number)});x.dataset.n=se.number;
  x.onfocus2=function(){showSeason(se.number)};sea.appendChild(x)});
 if(s.seasons.length<2)sea.style.display='none';showSeason(pick);setFocus(q('#detail .f'))})}
function playEp(s,e){play(e.streamUrl,s.title+' — S'+e.season+' E'+e.episode+(e.title?' · '+e.title:''),'e:'+e.id,e.positionMs>30000&&!e.watched?e.positionMs:0,e.subtitles)}
function playEpisode(id,title){get('/api/episodes/'+id,function(e){if(!e)return;play(e.streamUrl,title,'e:'+e.id,e.positionMs>30000&&!e.watched?e.positionMs:0,e.subtitles)})}

// ---------- plejer ----------
// zvuk: server u fajlu koji šalje ostavi samo jedan (browser na TV-u ne zna da bira), pa promjena = ponovo učitaj od istog mjesta
var snds=[],snd=0,sndId=null,sndT=null,sndRaw=false,vUrl='',startAt=0,vPause=false;
function sndLabel(){var b=q('#psnd');if(b)b.textContent=snds.length>1?'Zvuk: '+snds[snd].label:'Zvuk'}
function setSrc(sel){V.src=vUrl+(vUrl.indexOf('?')<0?'?':'&')+'web=1'+(sel?'&audio='+sel:'');spin(true)}
function sndReload(sel,keepPause){startAt=seekTo!=null?seekTo:(V.currentTime||startAt);vPause=keepPause&&V.paused;clearTimeout(seekT);seekTo=null;
 setSrc(sel);if(!vPause){var p=V.play();if(p&&p.catch)p.catch(function(){})}}
function nextSnd(){if(snds.length<2){toast(snds.length?'Ovaj fajl ima samo jedan zvuk':'Nema izbora zvuka za ovaj fajl');return}
 snd=(snd+1)%snds.length;sndLabel();toast('Zvuk: '+snds[snd].label);clearTimeout(sndT);
 sndT=setTimeout(function(){if(layer!='player'||!sndId)return;sndRaw=false;post('/api/audio/'+sndId+'?sel='+snds[snd].sel,{});sndReload(snds[snd].sel,true)},900)}
var V=q('#vid'),pkey=null,psubs=[],psub=-1,ovT=null,saveT=null,seekTo=null,seekT=null,toastT=null;
function play(url,title,key,startMs,subs){pkey=key;subCues={};subReq={};psubs=subs||[];q('#ptitle').textContent=title;q('#perr').style.display='none';
 qa('track',V).forEach(function(t){V.removeChild(t)});
 psubs=psubs.slice();psubs.forEach(addTrack);psub=psubs.length?0:-1;
 // ugrađeni titlovi iz MKV-a (server ih izvuče; prvi put može potrajati)
 var m=/\/api\/stream\/(\w+)\/(\d+)/.exec(url);if(m)get('/api/embsubs/'+m[1]+'/'+m[2],function(l){if(!l||!l.length||layer!='player')return;
  var had=psubs.length;l.forEach(function(e){e.emb=1;psubs.push(e);addTrack(e)});
  if(!had){for(var i=0;i<psubs.length;i++)if(/^(srp|scc|sr|hrv|scr|hr|bos|bs|cnr)/i.test(psubs[i].language||'')){psub=i;break}}
  applySub();if(psub>=0)toast('Titlovi: '+psubs[psub].label)});
 snds=[];snd=0;sndRaw=false;clearTimeout(sndT);sndLabel();sndId=m?m[1]+'/'+m[2]:null;vUrl=url;startAt=startMs/1000;vPause=false;
 if(sndId)(function(sid){get('/api/audio/'+sid,function(l){if(!l||sid!=sndId||layer!='player')return;snds=l;snd=sndCur(l);sndLabel()})})(sndId);
 q('#player').style.display='block';layer='player';history.pushState({l:'player'},'');setSrc('');
 barReset();V.style.transform='';
 V.onloadedmetadata=function(){if(startAt)V.currentTime=startAt;if(vPause)spin(false);applySub();applyFit()};
 V.oncanplay=function(){spin(false)};V.onwaiting=function(){spin(true)};V.onplaying=function(){spin(false)};
 V.ontimeupdate=upd;V.onended=function(){post('/api/watched',{key:pkey,watched:true});pkey=null;history.back()};
 V.onerror=function(){if(layer!='player')return;
  // TV ne prihvata fajl sa sakrivenim zvukovima → jednom probaj kakav jeste
  if(snds.length>1&&!sndRaw){sndRaw=true;tpLog('zvuk: TV odbio izmijenjeni fajl, puštam original');sndReload('file',false);return}
  spin(false);var e=q('#perr');e.innerHTML='Ovaj televizor ne može da pusti ovaj fajl u browser-u.<small>Pusti ga preko aplikacije „Media” na televizoru (server „{{NAME}}”) — ona podržava više formata.</small>';e.style.display='block'};
 var p=V.play();if(p&&p.catch)p.catch(function(){});showOv();clearInterval(saveT);saveT=setInterval(save,10000)}
// Titl crta stranica sama iz VTT-a sa servera (Hisense VIDAA ne daje tekst iz <track>, pa nije bilo ničega)
var subCues={},subReq={};
function addTrack(s){}
function vttT(t){var p=t.trim().replace(',','.').split(':'),s=0;for(var i=0;i<p.length;i++)s=s*60+parseFloat(p[i]);return s}
function parseVtt(txt){var out=[],b=txt.replace(/\r/g,'').split(/\n\s*\n/);
 for(var i=0;i<b.length;i++){var l=b[i].split('\n'),k=0;while(k<l.length&&l[k].indexOf('-->')<0)k++;if(k>=l.length)continue;
  var m=l[k].split('-->'),st=vttT(m[0]),en=vttT(m[1].trim().split(/\s+/)[0]),tx=l.slice(k+1).join('\n');
  if(tx.trim()&&!isNaN(st)&&!isNaN(en))out.push([st,en,tx])}
 out.sort(function(a,b){return a[0]-b[0]});return out}
function loadSubs(i){var s=psubs[i];if(!s||subCues[i]||subReq[i])return;subReq[i]=1;
 var x=new XMLHttpRequest();x.open('GET',s.emb?s.url:s.url+'?vtt=1');
 x.onload=function(){subReq[i]=0;if(x.status==200){subCues[i]=parseVtt(x.responseText);lastSubs='';drawSubs()}};
 x.onerror=function(){subReq[i]=0};x.send()}
function applySub(){if(psub>=0)loadSubs(psub);lastSubs='';drawSubs()}
function subHtml(x){return x.replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/&lt;(\/?)(i|b|u)&gt;/gi,'<'+'$1$2>').replace(/&lt;[^&]*&gt;/g,'').replace(/\{\\[^}]*\}/g,'')}
var lastSubs='';
function drawSubs(){var e=q('#psubs'),c=psub>=0?subCues[psub]:null,t=seekTo!=null?seekTo:V.currentTime,h=[];
 if(c&&c.length){var lo=0,hi=c.length-1,j=-1;while(lo<=hi){var mid=(lo+hi)>>1;if(c[mid][0]<=t){j=mid;lo=mid+1}else hi=mid-1}
  var act=[];for(var k=j;k>=0&&k>j-6;k--)if(c[k][1]>t)act.unshift(c[k][2]);
  act.forEach(function(tx){tx.split('\n').forEach(function(l){if(l.trim())h.push('<span style="background:'+SUBBG[sb][0]+'">'+subHtml(l)+'</span>')})})}
 var x=h.join('<br>');if(x!=lastSubs){lastSubs=x;e.innerHTML=x}}
setInterval(function(){if(layer=='player'&&psub>=0)drawSubs()},250);
function save(){if(!pkey||!V.duration||isNaN(V.duration))return;post('/api/progress',{key:pkey,positionMs:Math.floor(V.currentTime*1000),durationMs:Math.floor(V.duration*1000)})}
function closePlayer(ended){exitFull();if(!ended&&pkey)save();q('#psubs').innerHTML='';lastSubs='';clearInterval(saveT);clearTimeout(sndT);sndId=null;V.pause();V.removeAttribute('src');pkey=null;try{V.load()}catch(e){}
 q('#player').style.display='none';layer=q('#detail').style.display=='block'?'detail':'main';
 if(layer=='detail'){var keepPrev=window._prevFocus;if(window._reopen)setTimeout(window._reopen,400)}
 else if(tab=='home')showTab('home')}
function spin(on){q('#pspin').style.display=on?'block':'none'}
function upd(){drawSubs();var d=V.duration||0,c=seekTo!=null?seekTo:V.currentTime;q('#pbar i').style.width=(d?c/d*100:0)+'%';
 if(V.buffered.length&&d)q('#pbar s').style.width=(V.buffered.end(V.buffered.length-1)/d*100)+'%';
 q('#pcur').textContent=fmt(c*1000);q('#pdur').textContent=d?fmt(d*1000):'0:00'}
// LG webOS: browser sam prebaci video koji pokriva ekran u svoj fullscreen, gdje se crta SAMO video (nestane naš titl).
// Zato cijeli plejer (video + titl) stavimo u fullscreen preko stranice — nestanu i siva traka i klizač browsera.
// LG browser se ne predstavlja uvijek kao webOS — npr. „Linux; NetCast; U … SmartTV/10.0 Colt/2.0" (LG u vikendici)
var WEBOS=/Web0S|webOS|NetCast|Colt\//i.test(navigator.userAgent);
function fsEl(){return document.fullscreenElement||document.webkitFullscreenElement||null}
function fsReq(el){var f=el.requestFullscreen||el.webkitRequestFullscreen;if(!f){tpLog('fullscreen: nema API');return}
 try{var r=f.call(el);if(r&&r.catch)r.catch(function(e){tpLog('fullscreen odbijen: '+(e&&e.message))})}catch(e){tpLog('fullscreen greška: '+e.message)}}
if(WEBOS)['fullscreenchange','webkitfullscreenchange'].forEach(function(n){document.addEventListener(n,function(){var e=fsEl();tpLog('fullscreen: '+(e?(e.id||e.tagName):'izašao'))})});
// webOS browser drži svoju sivu traku na vrhu dok stranica nije u fullscreen-u → cijela stranica u fullscreen na prvi taster/klik
// (browser to dozvoljava samo uz pritisak), a plejer ide u ugniježđeni fullscreen preko nje
function goPage(){if(WEBOS&&!fsEl())fsReq(document.documentElement)}
function goFull(){if(!WEBOS||layer!='player')return;var p=q('#player');if(fsEl()!==p)fsReq(p)}
function exitFull(){var d=document;if(fsEl()!==q('#player'))return;try{var r=(d.exitFullscreen||d.webkitExitFullscreen).call(d);if(r&&r.catch)r.catch(function(){})}catch(e){}}
if(WEBOS){document.addEventListener('keydown',goPage,true);document.addEventListener('click',goPage,true)
 tpLog('webOS otvoren: '+navigator.userAgent+' | fullscreenEnabled='+document.fullscreenEnabled+' | ekran '+screen.width+'x'+screen.height+', prozor '+innerWidth+'x'+innerHeight)}
function showOv(){goFull();q('#pov').classList.remove('hide');q('#psubs').classList.add('up');clearTimeout(ovT);ovT=setTimeout(function(){if(!V.paused){q('#pov').classList.add('hide');q('#psubs').classList.remove('up')}},4000)}
function toast(t){q('#ptoast').style.color='';var e=q('#ptoast');e.textContent=t;e.style.display='block';clearTimeout(toastT);toastT=setTimeout(function(){e.style.display='none'},2200)}
function seek(delta){var d=V.duration||0;if(!d)return;if(seekTo==null)seekTo=V.currentTime;seekTo=Math.max(0,Math.min(d-1,seekTo+delta));upd();showOv();
 clearTimeout(seekT);seekT=setTimeout(function(){V.currentTime=seekTo;seekTo=null},600)}
var held=0,heldT=0;
// 3 i 4: crne trake UGRAĐENE u fajl — plejer ih sam izmjeri (mala sličica kadra svakih 1,5 s) pa sliku uveća ili razvuče preko njih
var FITS=[['contain','Original'],['cover','Popuni ekran'],['fill','Razvuci'],['contain','Bez traka – uvećaj'],['contain','Bez traka – razvuci']],NF=FITS.length,fit=0;
try{fit=+(localStorage.getItem('tpFit')||0)%NF}catch(e){}
var bar,barC=null,cueP=null;
function barReset(){bar={x:0,y:0,ok:0,hx:{},hy:{},fail:0,guess:0}}
barReset();
function barMode(h){var best=null,bc=0;for(var k in h)if(h[k]>bc){bc=h[k];best=+k}return bc>=3?best:null}
function barSample(){if(fit<3||!V.videoWidth||layer!='player'||(V.paused&&V.currentTime<0.5))return;
 var w=96,h=54,d;try{if(!barC){barC=document.createElement('canvas');barC.width=w;barC.height=h}var g=barC.getContext('2d');g.drawImage(V,0,0,w,h);d=g.getImageData(0,0,w,h).data}catch(e){bar.fail++;barGuess();return}
 function dark(x0,y0,dx,dy,n){var lit=0;for(var i=0;i<n;i++){var k=((y0+dy*i)*w+(x0+dx*i))*4;if(d[k]+d[k+1]+d[k+2]>60)lit++}return lit<=n*0.02}
 var t=0,b=0,l=0,r=0;while(t<h/2&&dark(0,t,1,0,w))t++;
 if(t>=h*0.4){bar.fail++;barGuess();return} // cijeli kadar taman (mračna scena, ili TV ne da sliku iz videa)
 while(b<h/2&&dark(0,h-1-b,1,0,w))b++;while(l<w/2&&dark(l,0,0,1,h))l++;while(r<w/2&&dark(w-1-r,0,0,1,h))r++;
 var y=Math.round(Math.min(t,b)/h*100)/100,x=Math.round(Math.min(l,r)/w*100)/100;
 bar.hy[y]=(bar.hy[y]||0)+1;bar.hx[x]=(bar.hx[x]||0)+1;
 var my=barMode(bar.hy),mx=barMode(bar.hx);
 if(my!=null&&mx!=null&&(my!=bar.y||mx!=bar.x||!bar.ok)){bar.y=my;bar.x=mx;bar.ok=1;bar.guess=0;applyFit()}}
// TV ne da da se izmjeri slika → za 16:9 fajl pretpostavi bioskopski format 2,39:1
function barGuess(){if(bar.ok||bar.guess||bar.fail<8||!V.videoWidth)return;
 if(Math.abs(V.videoWidth/V.videoHeight-16/9)<0.06){bar.y=(1-(16/9)/2.39)/2;bar.x=0;bar.guess=1;applyFit();toast('Trake ne mogu izmjeriti — uzimam 2,39:1')}}
setInterval(barSample,1500);
function cueFix(c){try{if(cueP){c.snapToLines=false;c.line=cueP.line;c.lineAlign='end';c.size=cueP.size;c.position=50}else{c.snapToLines=true;c.line='auto';c.lineAlign='start';c.size=100;c.position='auto'}}catch(e){}}
function cueAll(){for(var i=0;i<V.textTracks.length;i++){var t=V.textTracks[i];t.oncuechange=function(){var a=this.activeCues;if(a)for(var j=0;j<a.length;j++)cueFix(a[j])};if(t.activeCues)for(var j=0;j<t.activeCues.length;j++)cueFix(t.activeCues[j])}}
function applyFit(){var f=FITS[fit];V.style.objectFit=f[0];var b=q('#pfit');if(b)b.textContent='Slika: '+f[1];
 var tr='';cueP=null;
 if(fit>=3&&V.videoWidth){var SW=V.clientWidth||innerWidth,SH=V.clientHeight||innerHeight,vr=V.videoWidth/V.videoHeight,
  dw=Math.min(SW,SH*vr),dh=dw/vr,sx=SW/(dw*(1-2*bar.x)),sy=SH/(dh*(1-2*bar.y));
  if(fit==3){sx=sy=Math.max(sx,sy)}   // uvećaj: proporcije ostaju, višak sa strane se odsiječe
  sx=Math.min(sx,3);sy=Math.min(sy,3);
  if(sx>1.001||sy>1.001){tr='scale('+sx.toFixed(4)+','+sy.toFixed(4)+')';
   cueP={line:Math.min(100,(0.5+0.43/sy)*100),size:Math.min(100,92/sx)}}} // titl ostaje na dnu ekrana i ne izlazi sa strane
 V.style.transform=tr}
function nextFit(){fit=(fit+1)%NF;try{localStorage.setItem('tpFit',fit)}catch(e){}applyFit();
 toast('Slika: '+FITS[fit][1]+(fit>=3&&!bar.ok&&!bar.guess?' (mjerim trake…)':''))}
window.addEventListener('resize',applyFit);
applyFit();
var SUBCOL=[['#FFFFFF','bijela'],['#FFE45C','žuta'],['#7CF5A5','zelena'],['#6FD8FF','plava'],['#FFB070','narandžasta']];
var SUBBG=[['rgba(0,0,0,0)','bez pozadine'],['rgba(0,0,0,.55)','prozirna'],['rgba(0,0,0,.88)','crna']];
var SUBSZ=[['3.2rem','mala'],['4.4rem','srednja'],['5.6rem','velika'],['7rem','vrlo velika']];
var sc=0,sb=1,sz=1;
try{sc=+(localStorage.getItem('tpSubCol')||0)%SUBCOL.length;sb=+(localStorage.getItem('tpSubBg')||1)%SUBBG.length;sz=+(localStorage.getItem('tpSubSz')||1)%SUBSZ.length}catch(e){}
function applyCue(){var e=q('#psubs');e.style.color=SUBCOL[sc][0];e.style.fontSize=SUBSZ[sz][0];
 e.style.textShadow=sb==0?'0 0 .3rem #000,0 0 .3rem #000,0 .15rem .4rem #000':'none';
 qa('span',e).forEach(function(x){x.style.background=SUBBG[sb][0]});
 var a=q('#psc'),b=q('#psb'),c=q('#psz');if(a)a.textContent='Boja: '+SUBCOL[sc][1];if(b)b.textContent='Pozadina: '+SUBBG[sb][1];if(c)c.textContent='Veličina: '+SUBSZ[sz][1]}
function subStyle(w){if(w=='sc')sc=(sc+1)%SUBCOL.length;else if(w=='sb')sb=(sb+1)%SUBBG.length;else sz=(sz+1)%SUBSZ.length;
 try{localStorage.setItem('tpSubCol',sc);localStorage.setItem('tpSubBg',sb);localStorage.setItem('tpSubSz',sz)}catch(e){}
 applyCue();var e=q('#ptoast');toast('Titl: '+SUBCOL[sc][1]+' · '+SUBBG[sb][1]+' · '+SUBSZ[sz][1]);e.style.color=SUBCOL[sc][0]}
applyCue();
function pAct(a){if(a=='sc'||a=='sb'||a=='sz'){subStyle(a);showOv();return}if(a=='fit'){nextFit();showOv();return}if(a=='snd'){nextSnd();showOv();return}if(a=='pp'){if(V.paused){V.play();toast('▶')}else{V.pause();toast('❚❚')}}else if(a=='rw')seek(-10);else if(a=='ff')seek(30);
 else if(a=='sub'){if(!psubs.length){toast('Nema titlova');return}psub=psub+1>=psubs.length?-1:psub+1;applySub();toast(psub<0?'Titlovi: isključeni':'Titlovi: '+psubs[psub].label)}
 else if(a=='x')history.back();showOv()}
qa('.pb').forEach(function(b){b.onclick=function(ev){ev.stopPropagation();pAct(b.dataset.a)}});
q('#pbar').onclick=function(ev){ev.stopPropagation();var r=this.getBoundingClientRect(),d=V.duration||0;if(d){V.currentTime=(ev.clientX-r.left)/r.width*d;showOv()}};
V.onclick=function(){pAct('pp')};q('#player').onmousemove=function(){showOv()};
function playerKey(ev){var k=ev.keyCode;ev.preventDefault();
 if(isBack(k,ev)){history.back();return}
 if(k==13||k==415||k==19||k==179||k==10252||k==32){if(V.paused){V.play();toast('▶')}else{V.pause();toast('❚❚')}showOv();return}
 if(k==37||k==39||k==412||k==417){var now=Date.now();held=now-heldT<350?held+1:0;heldT=now;
  var step=held>20?120:held>8?60:held>3?30:10;seek((k==37||k==412?-1:1)*step);return}
 if(k==38){if(!psubs.length){toast('Nema titlova');return}psub=psub+1>=psubs.length?-1:psub+1;applySub();toast(psub<0?'Titlovi: isključeni':'Titlovi: '+psubs[psub].label);return}
 if(k==40){nextFit();showOv();return}
 if(k==52||k==100||k==406){nextSnd();showOv();return}
 if(k==49||k==97||k==403){subStyle('sc');showOv();return}
 if(k==50||k==98||k==404){subStyle('sb');showOv();return}
 if(k==51||k==99||k==405){subStyle('sz');showOv();return}}

var mouse=false,lastMove=0,keyLog=0;
// Daljinski kao pokazivač (Hisense VIDAA): dole stranica sama klizi kad kursor dođe do ivice, ali GORE browser umjesto toga
// otvori svoj meni/adresnu traku → traka ▲ ispod zaglavlja (klizi gore dok je kursor na njoj) + dugme „Na vrh" dolje desno.
// Skroluje body (html ima overflow:hidden), na nekim browserima prozor — pokrij oba.
function sTop(){return document.body.scrollTop||window.pageYOffset||document.documentElement.scrollTop||0}
function sTo(y){document.body.scrollTop=y;window.scrollTo(0,y)}
function sBy(d){var b=document.body,y=b.scrollTop;b.scrollTop=y+d;if(b.scrollTop==y)window.scrollBy(0,d)}
var upT=null;function upStop(){clearInterval(upT);upT=null}
function upState(){var d=mouse&&layer!='player'&&sTop()>40;document.body.classList.toggle('down',d);q('#upz').style.top=layer=='detail'?'0':'9rem';if(!d)upStop()}
window.addEventListener('scroll',upState);document.body.addEventListener('scroll',upState);setInterval(upState,400);
q('#upz').onmouseover=function(){if(upT)return;var n=0;upT=setInterval(function(){n++;sBy(-Math.max(12,Math.round(innerHeight*Math.min(0.12,0.03+n*0.0015))))},30)};  // ubrzava dok kursor stoji
q('#upz').onmouseout=upStop;
q('#upz').onclick=function(ev){ev.stopPropagation();sBy(-Math.round(innerHeight*0.7))};
q('#totop').onclick=function(ev){ev.stopPropagation();upStop();sTo(0)};
document.addEventListener('mousemove',function(){if(!mouse){mouse=true;document.body.classList.add('mouse');tpLog('mouse mode')}});
document.addEventListener('mouseover',function(ev){if(!mouse||layer=='player')return;var e=ev.target.closest&&ev.target.closest('.f');if(e&&e!=cur&&!e.closest('#top'))setFocus(e,true)});
document.addEventListener('click',function(ev){if(layer=='player')return;var e=ev.target.closest&&ev.target.closest('.f');if(!e)return;
 if(e.tagName=='INPUT'){setFocus(e,true);return}setFocus(e,true);if(e.onok)e.onok()});
document.addEventListener('keydown',function(ev){if(keyLog++<25)tpLog('key '+ev.keyCode+' '+ev.key)},true);
showTab('home');
// direktan link (dugme „Gledaj" u aplikaciji na računaru): /tv#movie/ID ili /tv#show/ID
function deepLink(){var h=location.hash||'',m;if((m=h.match(/^#movie\/(\d+)/)))openMovie(+m[1]);else if((m=h.match(/^#show\/(\d+)/)))openShow(+m[1]);else return;
 try{history.replaceState(null,'',location.pathname+location.search)}catch(e){}}
deepLink();window.addEventListener('hashchange',deepLink);
var bt=document.getElementById('boot');if(bt&&!document.getElementById('bootErr').textContent)bt.style.display='none';
tpLog('ok');
</script></body></html>"""
