# зсуви полів Axis — за справжнім компілятором (щоб стенд читав правильну пам'ять)
import subprocess,sys,os,re
b=os.path.expanduser('~/Library/Arduino15/packages/arduino/tools/avr-gcc/7.3.0-atmel3.6.1-arduino7/bin/avr-g++')
src=open('app/motion.cpp',encoding='utf-8').read(); src=src[:src.index('static Axis s_ax[2];')]
F='p v want ref local ts mode ready moving'.split()
src+='\n#include <stddef.h>\n'+''.join('extern const uint8_t O_%s[offsetof(Axis,%s)+1]; const uint8_t O_%s[offsetof(Axis,%s)+1]={1};\n'%(f,f,f,f) for f in F)+'extern const uint8_t O_SIZE[sizeof(Axis)]; const uint8_t O_SIZE[sizeof(Axis)]={1};\n'
open('build/off.cpp','w',encoding='utf-8').write(src)
subprocess.check_call([b,'-mmcu=atmega328p','-DF_CPU=32000000UL','-Os','-std=gnu++11','-w','-Iapp','-c','build/off.cpp','-o','build/off.o'])
o=subprocess.check_output([b.replace('avr-g++','avr-nm'),'-S','build/off.o']).decode()
d={}
for l in o.split('\n'):
    m=re.search(r' ([0-9a-f]+) R O_(\w+)',l)
    if m: d[m.group(2)]=int(m.group(1),16)-(m.group(2)!='SIZE')
t=open('sim/app_test.cpp',encoding='utf-8').read()
new='enum { '+', '.join('A_%s = %d'%(k.upper(),v) for k,v in d.items())+' };'
t=re.sub(r'enum \{ A_\w+ = .*?\};',new,t,count=1); open('sim/app_test.cpp','w',encoding='utf-8').write(t); print(new)
