#include "../app/src/main/cpp/clock.hpp"
#include <cassert>
#include <cmath>
#include <iostream>
int main(){
    ld::MidiClock c;
    for(int i=0;i<5;i++)assert(c.tremolo(i)==1);
    int64_t t=1000000000;
    c.message(0xfa,0,0,t);
    for(int i=0;i<=24;i++)c.message(0xf8,0,0,t+i*20833333LL);
    assert(c.active());assert(std::abs(c.barBeats()-1)<1e-8);
    assert(std::abs(c.tremolo(0)-.5f)<1e-5);
    assert(c.tremolo(1)<1e-5);assert(c.tremolo(2)>.9999f);
    c.message(0xf2,8,0,t+600000000);assert(std::abs(c.barBeats()-2)<1e-8);
    assert(c.tremolo(0)<1e-5);assert(c.tremolo(1)>.9999f);
    c.message(0xfc,0,0,t+610000000);for(int i=0;i<5;i++)assert(c.tremolo(i)==1);
    c.message(0xfb,0,0,t+620000000);assert(c.tremolo(0)<1e-5);
    for(int i=0;i<1000;i++)c.advance(.001);
    for(int i=0;i<5;i++)assert(c.tremolo(i)==1);
    c.message(0xfa,0,0,t+2000000000);assert(c.barBeats()==0);
    std::cout<<"Clock division tests passed\n";
}
