package kb.core

/** Stranica http://<server>:8696/upload — prevuci filmove ili folder serije iz bilo kog browser-a. */
internal val UPLOAD_PAGE = """<!doctype html>
<html lang="sr"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Tribe Play — {{NAME}}</title>
<style>
:root{--bg:#0D0F14;--panel:#141821;--surface:#1B202B;--hi:#252B38;--border:#2A3140;--text:#ECEFF4;--dim:#A7AFBE;--faint:#6B7385;--accent:#F5A524;--ok:#4ADE80;--err:#F87171}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);font:15px/1.45 system-ui,-apple-system,Segoe UI,Roboto,sans-serif}
.wrap{max-width:760px;margin:0 auto;padding:28px 16px 60px}
h1{font-size:24px;margin:0}.sub{color:var(--faint);font-size:13px;margin:2px 0 22px}
.seg{display:inline-flex;background:var(--surface);border:1px solid var(--border);border-radius:10px;padding:3px;margin-bottom:14px}
.seg button{border:0;background:none;color:var(--dim);font-weight:600;font-size:14px;font-family:inherit;padding:8px 18px;border-radius:7px;cursor:pointer}
.seg button.on{background:var(--accent);color:#1A1205}
.drop{border:2px dashed var(--border);border-radius:14px;padding:38px 16px;text-align:center;background:var(--panel);transition:border-color .15s,background .15s;cursor:pointer}
.drop.over{border-color:var(--accent);background:#1F1A10}
.drop b{display:block;font-size:17px;margin-bottom:4px}.drop span{color:var(--faint);font-size:13px}
.btns{margin-top:12px;display:flex;gap:8px;flex-wrap:wrap}
.btn{background:var(--hi);color:var(--text);border:1px solid var(--border);border-radius:8px;padding:8px 14px;font-weight:600;font-size:13px;font-family:inherit;cursor:pointer}
.free{color:var(--faint);font-size:12px;margin-top:10px}
.list{margin-top:22px;display:flex;flex-direction:column;gap:8px}
.item{background:var(--surface);border:1px solid var(--border);border-radius:10px;padding:10px 12px}
.row{display:flex;gap:10px;align-items:center}.name{flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap}
.st{font-size:12px;color:var(--dim);white-space:nowrap}.st.ok{color:var(--ok)}.st.err{color:var(--err)}
.bar{height:4px;background:var(--hi);border-radius:4px;margin-top:8px;overflow:hidden}.bar i{display:block;height:100%;width:0;background:var(--accent);transition:width .2s}
.sum{margin-top:16px;color:var(--dim);font-size:13px}
.tabs{display:flex;gap:22px;border-bottom:1px solid var(--border);margin-bottom:22px}
.tabs a{padding:10px 2px;color:var(--dim);font-weight:600;cursor:pointer;border-bottom:2px solid transparent;margin-bottom:-1px;user-select:none}
.tabs a.on{color:var(--text);border-color:var(--accent)}
.lib{display:flex;flex-direction:column;gap:8px}
.li{display:flex;gap:12px;align-items:center;background:var(--surface);border:1px solid var(--border);border-radius:10px;padding:8px 10px}
.li img,.li .ph{width:40px;height:60px;border-radius:6px;object-fit:cover;background:var(--hi);flex:none}
.li .t{flex:1;min-width:0}.li .t b{display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}.li .t span{font-size:12px;color:var(--faint)}
.del{background:none;border:1px solid #5A2A2A;color:var(--err);border-radius:8px;padding:7px 12px;font-weight:600;font-size:13px;font-family:inherit;cursor:pointer}
.del:hover{background:#2A1515}.del:disabled{opacity:.5;cursor:default}
.libsum{color:var(--dim);font-size:13px;margin-bottom:12px}
.off{background:#2A1515;border:1px solid #5A2A2A;color:var(--err);padding:12px 14px;border-radius:10px;margin-bottom:16px;display:none}
</style></head><body><div class="wrap">
<h1>{{NAME}}</h1>
<div class="sub">Tribe Play server</div>
<div class="tabs"><a id="t-send" class="on">Pošalji</a><a id="t-lib">Biblioteka</a></div>
<div id="p-lib" style="display:none"><div class="libsum" id="libsum">Učitavam…</div><div class="lib" id="lib"></div></div>
<div id="p-send">
<div class="sub" style="margin-top:-10px">Fajlovi idu pravo u biblioteku, skeniranje kreće samo.</div>
<div class="off" id="off">Primanje fajlova je isključeno na ovom serveru.</div>
<div class="seg"><button id="k-movie" class="on">Filmovi</button><button id="k-show">Serije</button></div>
<div class="drop" id="drop"><b>Prevuci fajlove ili foldere ovdje</b><span id="hint">Filmovi: video fajlovi (i titlovi pored njih)</span></div>
<div class="btns"><button class="btn" id="pickF">Izaberi fajlove</button><button class="btn" id="pickD">Izaberi folder</button></div>
<input type="file" id="inF" multiple hidden><input type="file" id="inD" webkitdirectory multiple hidden>
<div class="free" id="free"></div>
<div class="list" id="list"></div><div class="sum" id="sum"></div>
</div></div><script>
var kind='movie',queue=[],busy=false,doneBytes=0,totalBytes=0;
var VID=/\.(mkv|mp4|avi|m4v|mov|wmv|ts|m2ts|webm|mpg|mpeg|flv|srt|ass|ssa|sub|idx|vtt)${'$'}/i;
function el(id){return document.getElementById(id)}
function gb(b){return b>=1073741824?(b/1073741824).toFixed(1).replace('.',',')+' GB':Math.round(b/1048576)+' MB'}
function setKind(k){kind=k;el('k-movie').className=k=='movie'?'on':'';el('k-show').className=k=='show'?'on':'';
 el('hint').textContent=k=='movie'?'Filmovi: video fajlovi (i titlovi pored njih)':'Serije: prevuci cijeli folder serije (sa sezonama)';info()}
el('k-movie').onclick=function(){setKind('movie')};el('k-show').onclick=function(){setKind('show')};
function info(){fetch('/api/upload/info').then(function(r){return r.json()}).then(function(j){
 el('off').style.display=j.accept?'none':'block';var f=kind=='movie'?j.freeMovies:j.freeShows;
 el('free').textContent=f!=null?'Slobodno na serveru: '+gb(f):''}).catch(function(){})}
info();
function add(file,rel){if(!VID.test(file.name))return;var it={file:file,rel:rel||file.name,kind:kind};
 var d=document.createElement('div');d.className='item';d.innerHTML='<div class="row"><div class="name"></div><div class="st">čeka</div></div><div class="bar"><i></i></div>';
 d.querySelector('.name').textContent=it.rel;it.el=d;el('list').appendChild(d);queue.push(it);totalBytes+=file.size;next()}
function walk(entry,path){if(entry.isFile){entry.file(function(f){add(f,path+f.name)})}
 else if(entry.isDirectory){var r=entry.createReader();(function read(){r.readEntries(function(es){if(!es.length)return;es.forEach(function(e){walk(e,path+entry.name+'/')});read()})})()}}
var drop=el('drop');
drop.ondragover=function(e){e.preventDefault();drop.classList.add('over')};
drop.ondragleave=function(){drop.classList.remove('over')};
drop.ondrop=function(e){e.preventDefault();drop.classList.remove('over');var items=e.dataTransfer.items;
 if(items&&items.length&&items[0].webkitGetAsEntry){for(var i=0;i<items.length;i++){var en=items[i].webkitGetAsEntry();if(en)walk(en,'')}}
 else{for(var j=0;j<e.dataTransfer.files.length;j++)add(e.dataTransfer.files[j])}};
drop.onclick=function(){el('inF').click()};el('pickF').onclick=function(){el('inF').click()};el('pickD').onclick=function(){el('inD').click()};
el('inF').onchange=function(){for(var i=0;i<this.files.length;i++)add(this.files[i]);this.value=''};
el('inD').onchange=function(){for(var i=0;i<this.files.length;i++)add(this.files[i],this.files[i].webkitRelativePath);this.value=''};
function st(it,t,c){var s=it.el.querySelector('.st');s.textContent=t;s.className='st'+(c?' '+c:'')}
function sum(){el('sum').textContent=totalBytes?('Poslato '+gb(doneBytes)+' od '+gb(totalBytes)):''}
function q(it){return 'kind='+it.kind+'&size='+it.file.size+'&rel='+encodeURIComponent(it.rel)}
function next(){if(busy)return;var it=queue.shift();if(!it){sum();return}busy=true;st(it,'provjeravam…');
 fetch('/api/upload/check?'+q(it)).then(function(r){return r.text()}).then(function(t){
  if(t=='exists'){st(it,'već postoji','ok');it.el.querySelector('i').style.width='100%';doneBytes+=it.file.size;busy=false;sum();next();return}
  var x=new XMLHttpRequest(),t0=Date.now();x.open('PUT','/api/upload?'+q(it));
  x.upload.onprogress=function(e){var p=e.loaded/it.file.size;it.el.querySelector('i').style.width=(p*100)+'%';
   var sp=e.loaded/Math.max(1,(Date.now()-t0)/1000);st(it,Math.round(p*100)+'% · '+gb(sp)+'/s');el('sum').textContent='Poslato '+gb(doneBytes+e.loaded)+' od '+gb(totalBytes)};
  x.onload=function(){if(x.status<300){st(it,'✓ poslato','ok');it.el.querySelector('i').style.width='100%'}else st(it,x.responseText||('greška '+x.status),'err');
   doneBytes+=it.file.size;busy=false;sum();info();next()};
  x.onerror=function(){st(it,'veza prekinuta','err');busy=false;next()};
  x.setRequestHeader('Content-Type','application/octet-stream');x.send(it.file)
 }).catch(function(){st(it,'server nedostupan','err');busy=false;next()})}

function tab(t){el('t-send').className=t=='send'?'on':'';el('t-lib').className=t=='lib'?'on':'';
 el('p-send').style.display=t=='send'?'':'none';el('p-lib').style.display=t=='lib'?'':'none';if(t=='lib')lib()}
el('t-send').onclick=function(){tab('send')};el('t-lib').onclick=function(){tab('lib')};
function lib(){fetch('/api/library/list').then(function(r){return r.json()}).then(function(j){
 var box=el('lib');box.innerHTML='';var tot=0;
 j.items.forEach(function(i){tot+=i.size;var d=document.createElement('div');d.className='li';
  d.innerHTML=(i.poster?'<img loading="lazy">':'<div class="ph"></div>')+'<div class="t"><b></b><span></span></div>'+(j.allowDelete?'<button class="del">Obriši</button>':'');
  if(i.poster)d.querySelector('img').src=i.poster;
  d.querySelector('b').textContent=i.title+(i.year?' ('+i.year+')':'');
  d.querySelector('span').textContent=(i.type=='show'?'Serija · '+i.count+(i.count==1?' epizoda':' epizoda')+' · ':'Film · ')+gb(i.size);
  var b=d.querySelector('.del');if(b)b.onclick=function(){
   if(!confirm('Obrisati „'+i.title+'”'+(i.type=='show'?' (svih '+i.count+' epizoda)':'')+' sa servera? Fajlovi se brišu trajno ('+gb(i.size)+').'))return;
   b.disabled=true;b.textContent='Brišem…';
   fetch('/api/library/'+i.type+'/'+i.id,{method:'DELETE'}).then(function(r){return r.text().then(function(t){
    if(r.ok){d.remove();lib();info()}else{alert(t);b.disabled=false;b.textContent='Obriši'}})})};
  box.appendChild(d)});
 el('libsum').textContent=j.items.length?(j.items.length+' naslova · '+gb(tot)+(j.allowDelete?'':' · brisanje sa drugih uređaja nije dozvoljeno (uključi „Upravljanje sa drugih uređaja” u podešavanjima servera)')):'Biblioteka je prazna.';
}).catch(function(){el('libsum').textContent='Server nedostupan.'})}
if(location.hash=='#biblioteka')tab('lib');
</script></body></html>"""
