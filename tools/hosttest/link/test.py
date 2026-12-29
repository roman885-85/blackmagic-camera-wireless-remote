# -*- coding: utf-8 -*-
import socket,struct,subprocess,time,random,sys
L=sys.argv[1]+'/'      # тека зі зібраним host (див. ../run.sh)
h=subprocess.Popen([L+'host'],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL,text=True); time.sleep(.3)
s=socket.socket(socket.AF_INET,socket.SOCK_DGRAM); s.settimeout(.4); A=('127.0.0.1',5906); me=0x11223344; good=bad=0
def pk(t,b,who=None): s.sendto(b'BL\x01'+t+struct.pack('<I',who or me)+b,A)
def ack(q):
    end=time.time()+.5
    while time.time()<end:
        try: d=s.recv(2000)
        except socket.timeout: return None
        if d[:4]==b'BL\x01A' and struct.unpack('<I',d[4:8])[0]==q: return struct.unpack('<h',d[8:10])[0]
def state(z=''): h.stdin.write((z or 'x')+'\n'); h.stdin.flush(); a=h.stdout.readline().rstrip('\n').split(' ',1); return int(a[0]),a[1]
def ok(c,n,x=''):
    global good,bad
    if c: good+=1
    else: bad+=1
    print('ok ' if c else 'ПОГАНО',n,x)
run=lambda q,b,st,fl,n: pk(b'K',struct.pack('<IBBBBI',q,4,b,st,fl,n)); stop=lambda q,n: pk(b'K',struct.pack('<IBI',q,5,n))
move=lambda n,p,t: pk(b'M',struct.pack('<Ihhhh',n,int(p*1000),int(t*1000),0,0)); x=lambda n: pk(b'X',struct.pack('<I',n))
move(1000,.5,-.2); time.sleep(.05); run(1,3,2,3,1010); r=ack(1); st=state(); ok(r==1 and st==(3,'M0.50,-0.20;S1;R3,2,1,1;'),'пуск після руху: спершу «стоп» голові, тоді програма',(r,st))
run(1,3,2,3,1010); r=ack(1); st=state(); ok(r==1 and st==(3,''),'той самий пуск удруге — лише підтверджено',(r,st))
move(1005,.5,0); x(1006); time.sleep(.05); st=state(); ok(st==(3,'m!s!'),'запізнілі рух і «стоп» програми не зривають',st)
stop(2,1020); r=ack(2); st=state(); ok(r==1 and st==(-1,'S;'),'«стоп» із підтвердженням',(r,st))
stop(2,1020); r=ack(2); st=state(); ok(r==1 and st==(-1,''),'повтор «стоп» — лише підтверджено',(r,st))
run(3,4,0,0,1015); r=ack(3); st=state(); ok(r==-15 and st==(-1,'s!'),'пуск, що запізнився за «стоп», не виконано',(r,st))
run(4,8,0,0,1030); r=ack(4); ok(r==-14,'порожній банк',r); run(5,12,0,0,1031); r=ack(5); ok(r==-13,'немає такого банку',r); run(6,7,0,0,1032); r=ack(6); ok(r==-11,'немає радіомодуля',r); state()
# з 2.2.13 клієнт каже, кому команда: 1 — голові, 2 — зуму й фокусу, 3 (або старий клієнт, без байта) — усім
lens=lambda n,z,f,w=2: pk(b'M',struct.pack('<IhhhhhhB',n,0,0,int(z*1000),int(f*1000),int(z*10000),int(f*10000),w))
run(20,4,0,0,1040); r=ack(20); state(); lens(1041,.1234,-.5); time.sleep(.05); st=state(); ok(r==1 and st==(4,'M2:0.00,0.00,0.1234,-0.5000;'),'зум і фокус під час програми: програма йде, швидкість точна',st)
pk(b'X',struct.pack('<IB',1042,2)); time.sleep(.05); st=state(); ok(st==(4,'S2;'),'«стоп» зуму й фокусу програми не спиняє',st)
pk(b'K',struct.pack('<IBIB',21,5,1043,2)); r=ack(21); st=state(); ok(r==1 and st==(4,'S2;'),'той самий «стоп» із підтвердженням',(r,st))
pk(b'M',struct.pack('<IhhhhhhB',1044,300,0,0,0,0,0,1)); time.sleep(.05); st=state(); ok(st==(-1,'M1:0.30,0.00,0.0000,0.0000;'),'рух голови — лише голові',st)
pk(b'M',struct.pack('<Ihhhhhh',1045,300,0,250,0,2500,0)); time.sleep(.05); st=state(); ok(st==(-1,'M0.30,0.00;'),'клієнт без байта «кому» — усім, як було',st)
run(22,4,0,0,1046); ack(22); state(); x(1047); time.sleep(.05); st=state(); ok(st==(-1,'S;'),'«стоп» без байта спиняє все',st)
pk(b'K',struct.pack('<IBBBB',7,4,3,0,0)); r=ack(7); st=state(); ok(r==-1 and st==(-1,''),'обрізаний пуск не виконано',(r,st))
pk(b'K',struct.pack('<IB',8,5)); r=ack(8); st=state(); ok(r==-1 and st==(-1,''),'обрізаний «стоп» не виконано',(r,st))
pk(b'K',struct.pack('<IB',9,1)); ok(ack(9)==1,'«оновити значення» — як було'); pk(b'K',struct.pack('<IB',10,0)); ok(ack(10)==-1,'невідома дія — як було')
pk(b'C',struct.pack('<IH',11,4)+b'\xff\x00\x00\x00'); r=ack(11); pk(b'C',struct.pack('<IH',11,4)+b'\xff\x00\x00\x00'); ok(r==1 and ack(11)==1,'пакет камери: повтор не виконано вдруге',r)
pk(b'H',struct.pack('<II',0,0)); d=s.recv(2000); ok(d[:4]==b'BL\x01S','стан — як було',len(d))
for i in range(3000): s.sendto(b'BL\x01'+bytes([random.choice(b'HMXECK')])+bytes(random.randrange(256) for _ in range(random.randrange(0,40))),A)
time.sleep(.3)
try:
    while True: s.recv(2000)
except socket.timeout: pass
state('z'); pk(b'H',struct.pack('<II',0,0)); d=s.recv(2000); ok(d[:4]==b'BL\x01S' and h.poll() is None,'3000 випадкових пакетів — живий',len(d))
print('добре',good,'погано',bad); h.kill()
