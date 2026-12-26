#pragma once
#include <Arduino.h>

// INDEX_HTML (стара сторінка /simple) прибрано 01.12.2026: мертвий код, на неї ніщо не посилалося.

// Страница настройки Wi-Fi: выбрать сеть, ввести пароль, посмотреть состояние
static const char WIFI_HTML[] PROGMEM = R"HTML(<!doctype html>
<html lang="ru"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>BMPCC — Wi-Fi моста</title>
<style>
body{font-family:system-ui,sans-serif;background:#111;color:#eee;margin:0 auto;padding:16px;max-width:560px}
h1{font-size:20px;margin:0 0 12px}
.st{padding:10px 12px;border-radius:8px;background:#222;margin-bottom:12px;line-height:1.5}
.st.ok{background:#14361c}.st.bad{background:#4a1a1a}.st.wait{background:#4a3a10}
.row{display:flex;align-items:center;gap:8px;margin:8px 0}
.row label{width:90px;color:#aaa}
input,select{flex:1;font-size:18px;padding:8px;background:#222;color:#eee;border:1px solid #444;border-radius:8px;min-width:0}
button{background:#333;color:#eee;border:0;border-radius:8px;padding:10px 16px;font-size:18px;cursor:pointer}
button:active{background:#666}
button.main{background:#1d5fa8}
a{color:#8cf}small{color:#888}
</style></head><body>
<h1>Wi-Fi моста</h1>
<div class="st" id="st">Загрузка…</div>

<div class="row"><label>Сети</label><select id="sel" onchange="pick()"><option value="">поиск сетей…</option></select><button onclick="scan()" title="Обновить список">↻</button></div>
<div class="row"><label>Имя сети</label><input id="ssid" autocomplete="off" autocapitalize="off" maxlength="32"></div>
<div class="row"><label>Пароль</label><input id="pass" type="password" autocomplete="off" maxlength="63"></div>
<p><button class="main" onclick="save()">Подключить</button>
<button onclick="if(confirm('Забыть сохранённую сеть? Мост останется на своей точке BMPCC-Bridge.'))forget()">Забыть сеть</button></p>
<p><small>После подключения мост открывается по <b id="host">bmpcc.local</b> или по IP из строки состояния.
Если к своей сети подключиться не удаётся, мост сам поднимает точку BMPCC-Bridge — зайдите на неё и исправьте настройки.</small></p>
<p><a href="/">← к пульту</a></p>

<script>
const $=id=>document.getElementById(id);
const R={'network not found':'сеть не найдена','wrong password':'неверный пароль','connection failed':'не удалось подключиться','disconnected':'нет связи'};
function status(){fetch('/api/wifi').then(r=>r.json()).then(s=>{
  const e=$('st');let t,c='st';
  if(s.state=='connected'){c+=' ok';t='Подключено к «'+s.saved+'», IP '+s.staIp+' ('+s.rssi+' дБм)';}
  else if(s.state=='connecting'){c+=' wait';t='Подключаюсь к «'+s.saved+'»…';}
  else if(s.state=='failed'){c+=' bad';t='Нет связи с «'+s.saved+'»'+(s.reason?': '+(R[s.reason]||s.reason):'')+'. Мост пробует снова.';}
  else t='Сеть не задана. Работает только своя точка BMPCC-Bridge.';
  if(s.apIp)t+='<br>Своя точка BMPCC-Bridge: '+s.apIp;
  e.className=c;e.innerHTML=t;$('host').textContent=s.host;
  if(s.saved&&!$('ssid').value&&document.activeElement!==$('ssid'))$('ssid').placeholder=s.saved;
}).catch(()=>{$('st').className='st wait';$('st').textContent='Нет связи с мостом (возможно, он переключается на новую сеть)…';});}
function scan(){$('sel').innerHTML='<option value="">поиск сетей…</option>';poll();}
function poll(){fetch('/api/wifi/scan').then(r=>r.json()).then(d=>{
  if(d.running){setTimeout(poll,1200);return;}
  const s=$('sel');s.innerHTML='<option value="">— выберите сеть —</option>';
  d.networks.forEach(n=>{const o=document.createElement('option');o.value=n.ssid;o.textContent=n.ssid+' ('+n.rssi+' дБм)'+(n.open?' — открытая':'');s.appendChild(o);});
}).catch(()=>setTimeout(poll,2000));}
function pick(){const v=$('sel').value;if(v){$('ssid').value=v;$('pass').focus();}}
function post(path,body){return fetch(path,{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:new URLSearchParams(body)}).then(r=>r.json());}
function save(){const ssid=$('ssid').value.trim();if(!ssid){alert('Укажите имя сети');return;}
  post('/api/wifi/save',{ssid,pass:$('pass').value}).then(r=>{if(!r.ok)alert(r.error||'ошибка');else{$('pass').value='';status();}});}
function forget(){post('/api/wifi/forget',{}).then(status);}
scan();status();setInterval(status,1500);
</script></body></html>)HTML";
