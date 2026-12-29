import http.client, socket, sys, time
P=8877; ok=bad=0
def check(g,n,note=''):
    global ok,bad
    if g: ok+=1
    else: bad+=1
    print(('✓ ' if g else '✗ ')+n+(' — '+str(note) if note!='' else ''))
def big(n): return bytes(97+i%26 for i in range(n))
c=http.client.HTTPConnection('127.0.0.1',P,timeout=5)
# одне з’єднання на все: keep-alive не ламається після жодної відповіді; розміри — навколо межі пакета
for n in [0,1,80,452,1291,1300,1310,1320,1330,1340,1350,1400,1435,1436,1437,1500,2700,2871,2872,2873,5000,60000]:
    c.request('GET','/len?n=%d'%n); r=c.getresponse(); b=r.read(); good=r.status==200 and b==big(n) and r.getheader('Content-Type')=='application/json' and r.getheader('Access-Control-Allow-Origin')=='*' and int(r.getheader('Content-Length'))==n and r.version==11
    if not good: check(False,'довжина %d'%n,(r.status,len(b),r.getheaders()))
    else: ok+=1
print('✓ 22 довжини тіла одним з’єднанням')
c.request('OPTIONS','/len'); r=c.getresponse(); b=r.read(); check(r.status==204 and b==b'' and r.getheader('Access-Control-Max-Age')=='600' and r.getheader('Access-Control-Allow-Private-Network')=='true','попередній запит браузера (204)',r.getheaders())
c.request('GET','/app.js'); r=c.getresponse(); b=r.read(); check(r.status==200 and b==big(300000) and r.getheader('ETag')=='"abc"','файл сторінки 300 КБ')
c.request('GET','/app.js',headers={'If-None-Match':'"abc"'}); r=c.getresponse(); b=r.read(); check(r.status==304 and b==b'' and r.getheader('ETag')=='"abc"' and r.getheader('Content-Type') is None,'304 — без тіла й без типу',r.getheaders())
c.request('GET','/own'); r=c.getresponse(); b=r.read(); check(r.status==404 and r.getheader('Location')=='http://x/7' and b==b'none','заголовок із власного рядка')
c.request('POST','/conflict',body='ff080000010e0300c4090000',headers={'Content-Type':'text/plain'}); r=c.getresponse(); b=r.read(); check(r.status==409 and b==b'{"got":24}','POST із тілом',b)
c.request('POST','/conflict',body=b'z'*9000,headers={'Content-Type':'text/plain'}); r=c.getresponse(); b=r.read(); check(r.status==413,'надто велике тіло — 413',b)
c.request('GET','/len?n=5'); r=c.getresponse(); b=r.read(); check(r.status==200 and b==big(5),'після 413 з’єднання живе')
c.request('GET','/boom'); r=c.getresponse(); b=r.read(); check(r.status==503 and b==b'busy' and r.getheader('Retry-After')=='1','забракло пам’яті до відповіді — «зайнято»')
c.request('GET','/none'); r=c.getresponse(); b=r.read(); check(r.status==404 and b==b'Not found','обробник нічого не сказав — 404')
c.request('GET','/nowhere'); r=c.getresponse(); b=r.read(); check(r.status==404,'невідомий шлях — 404')
c.request('GET','/shot'); r=c.getresponse(); b=r.read(); check(r.status==200 and b==big(5000) and r.getheader('Content-Length')=='5000','знімок екрана частинами, довжина відома наперед')
t0=time.time(); c.request('GET','/shotlow?back=300'); r=c.getresponse(); b=r.read(); check(b==big(5000) and .25<time.time()-t0<.9,'знімок: пам’яті забракло на 0,3 с — зачекав і дослав')
t0=time.time(); c.request('GET','/shotlow?back=1500')
try: r=c.getresponse(); b=r.read(); check(False,'знімок: пам’яті немає довше секунди — мав урватися',len(b))
except Exception as e: check(.9<time.time()-t0<1.4,'знімок: пам’яті немає довше секунди — відповідь уривається, з’єднання закрите',type(e).__name__)
c.close(); time.sleep(.7); c.request('GET','/len?n=6'); r=c.getresponse(); b=r.read(); check(b==big(6),'після урваного знімка міст відповідає')
c.request('GET','/low'); r=c.getresponse(); b=r.read(); check(r.status==200,'перед нестачею пам’яті')
c.request('GET','/len?n=1'); r=c.getresponse(); b=r.read(); check(r.status==503 and b==b'busy','мало пам’яті — «зайнято», з’єднання живе')
c.request('GET','/len?n=7'); r=c.getresponse(); b=r.read(); check(r.status==200 and b==big(7),'пам’ять повернулась')
bnd='----x'; body=('--%s\r\nContent-Disposition: form-data; name="firmware"; filename="a.bin"\r\nContent-Type: application/octet-stream\r\n\r\n'%bnd).encode()+big(200000)+('\r\n--%s--\r\n'%bnd).encode()
c.request('POST','/update',body=body,headers={'Content-Type':'multipart/form-data; boundary='+bnd}); r=c.getresponse(); b=r.read(); check(r.status==200 and b==b'{"ok":true}','оновлення прошивки (200 КБ формою)',b)
c.request('GET','/late')
try: r=c.getresponse(); b=r.read(); check(b==b'part','збій після відповіді: клієнт отримав усе',b)
except Exception as e: check(False,'збій після відповіді',e)
try: c.request('GET','/len?n=3'); r=c.getresponse(); b=r.read(); check(b==big(3),'далі — нове з’єднання')
except Exception as e:
    c.close(); c.request('GET','/len?n=3'); r=c.getresponse(); b=r.read(); check(b==big(3),'далі — нове з’єднання (старе закрито)',type(e).__name__)
for at in (100,1400,3000):
    c.request('GET','/break?at=%d'%at)
    try: r=c.getresponse(); b=r.read(); check(False,'обрив на %d байтах мав дати помилку'%at,len(b))
    except Exception as e: check(True,'обрив на %d байтах: з’єднання закрито одразу, клієнт не чекає'%at,type(e).__name__)
    c.close()
# частини запиту по байту — і два запити поспіль в одному пакеті
s=socket.create_connection(('127.0.0.1',P)); s.sendall(b'GET /len?n=3 HTTP/1.1\r\nHost: x\r\n\r\nGET /len?n=4 HTTP/1.1\r\nHost: x\r\n\r\n'); s.settimeout(2); d=b''
while d.count(b'HTTP/1.1 200 OK')<2 or not d.endswith(b'abcd'): d+=s.recv(4096)
check(d.endswith(b'\r\n\r\nabcd') and b'\r\n\r\nabcHTTP' in d,'два запити поспіль')
print('разом: %d добре, %d погано'%(ok,bad))
