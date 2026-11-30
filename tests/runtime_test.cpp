#include "../app/src/main/cpp/timeline.hpp"
#include <cassert>
#include <iostream>
int main(){
    ld::Timeline<3> q;
    assert(q.push({{0x90,60,90},2000,1,0}));
    assert(q.push({{0x80,60,0},1000,2,0}));
    assert(q.push({{0x90,64,90},1000,3,0}));
    assert(!q.push({}));
    assert(q.pop().seq==2);assert(q.pop().seq==3);assert(q.pop().seq==1);assert(q.empty());
    q.push({});q.clear();assert(q.empty());
    assert(ld::frameOffset(999,1000,48000,256)==0);
    assert(ld::frameOffset(1000+1000000,1000,48000,256)==48);
    assert(ld::frameOffset(1001,1000,48000,256)==1);
    assert(ld::frameOffset(1000+10000000,1000,48000,256)==256);
    ld::MidiClock c;
    int64_t t=1000000000;
    c.message(0xfa,0,0,t);
    for(int i=0;i<48;i++){
        c.message(0xf8,0,0,t+i*20833333LL);
        if(i>=2)assert(c.locked());
        for(int j=0;j<1000;j++)c.advance(1./48000);
    }
    assert(std::abs(c.bpm()-120)<.01);
    assert(c.active());
    c.message(0xfc,0,0,t+1000000000);assert(!c.active());assert(c.advance(.001)==1);
    c.message(0xf2,8,0,t+1000000000);c.message(0xfb,0,0,t+1000000000);
    assert(c.active());assert(std::abs(c.beatPhase())<.001);
    for(int i=0;i<1000;i++)c.advance(.001);
    assert(!c.locked());assert(c.advance(.001)==1);
    c.reset();assert(!c.isRunning());assert(c.bpm()==0);
    std::cout<<"Timeline and MIDI clock tests passed\n";
}
