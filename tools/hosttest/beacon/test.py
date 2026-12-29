# -*- coding: utf-8 -*-
import sys
# незалежна перевірка за описом Bluetooth Core (Vol 6 Part B, 3.1–3.2): регістри зсуву — списками, як на малюнках документа
def white(ch):
    p=[1]+[ch>>i&1 for i in (5,4,3,2,1,0)]           # позиція 0 = 1, позиції 1..6 — номер каналу, старший біт першим
    while True:
        o=p[6]; yield o
        p=[o,p[0],p[1],p[2],p[3]^o,p[4],p[5]]
def crc(bits):
    r=[0x555555>>i&1 for i in range(24)]             # позиція i — розряд i
    taps={0,1,3,4,6,9,10}
    for b in bits:
        f=r[23]^b; r=[f]+[r[i-1]^(f if i in taps else 0) for i in range(1,24)]
    return [r[i] for i in range(23,-1,-1)]           # позиція 23 — першою
ok=0
for l in sys.stdin:
    who,k,ch,h=l.split(); who=int(who); k=int(k); d=bytes.fromhex(h)
    air=[x>>i&1 for x in d for i in range(7,-1,-1)]  # nRF24: старший біт першим
    w=white(37+k); bits=[b^next(w) for b in air]
    pdu=[sum(bits[8*i+j]<<j for j in range(8)) for i in range(14)]
    assert bits[112:]==crc(bits[:112]),(l,"crc")
    assert pdu[0]==0x42 and pdu[1]==12 and pdu[8:]==[5,255,255,255,who,37+k],pdu
    a=0x8E89BED6; aa=[a>>i&1 for i in range(32)]; n=[0x6B,0x7D,0x91,0x71]; assert aa==[x>>i&1 for x in n for i in range(7,-1,-1)]
    ok+=1; print("канал nRF24 %2s = Bluetooth %d, модуль %s: пакет розкодовано, CRC збігся, адреса %s"%(ch,37+k,"блока" if who else "моста",":".join("%02X"%x for x in reversed(pdu[2:8]))))
print("маячок: вірних пакетів %d з 6"%ok); sys.exit(ok != 6)
