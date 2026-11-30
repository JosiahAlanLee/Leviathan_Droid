#include "../app/src/main/cpp/transport.hpp"
#include <cassert>
#include <cmath>
#include <iostream>
#include <memory>
#include <vector>
using namespace ld;
constexpr int64_t pulse=20833333;
void tick(Synth& s,TransportJournal& j,int64_t ns,uint64_t& seq){
    j.record(0xf8,0,0,ns,++seq);s.timedEvent({0xf8,0,0},ns);
}
int main(){
    TransportJournal journal;
    uint64_t seq=0;int64_t time=1000000000;
    auto s=std::make_unique<Synth>();
    s->event({0x100,32,3}); // six ticks per register step
    journal.record(0xfa,0,0,time,++seq);s->timedEvent({0xfa,0,0},time);
    for(int i=0;i<19;i++){time+=pulse;tick(*s,journal,time,seq);}
    assert(s->clockRunning()&&std::abs(s->bpmMilli()-120000)<10);
    assert(s->byteWord(0)==3);
    double phase=s->clockBarBeats();float gain=s->clockTremolo(2);
    s->event({0x90,60,100});std::vector<float> audio(256);
    s->render(audio.data(),128);
    s->panic(); // local flush, no transport reset
    assert(s->clockRunning()&&std::abs(s->bpmMilli()-120000)<10);
    assert(s->byteWord(0)==3);assert(s->clockBarBeats()>=phase);
    s->render(audio.data(),128);for(float v:audio)assert(v==0);
    for(int i=0;i<5;i++){time+=pulse;tick(*s,journal,time,seq);}
    assert(s->byteWord(0)==4);
    // No stream: five pulses (and no Start) still advance authoritative phase.
    for(int i=0;i<5;i++){time+=pulse;journal.record(0xf8,0,0,time,++seq);}
    s=std::make_unique<Synth>();
    s->restoreClock(journal.producerSnapshot(),time);
    assert(s->clockRunning()&&std::abs(s->bpmMilli()-120000)<10);
    assert(std::abs(s->clockBarBeats()-28./24)<1e-8);
    assert(std::abs(s->clockTremolo(2)-gain)>.01f);
    // A held note on the new stream must still have actual tempo modulation.
    s->event({0xb0,18,127});s->event({0x90,60,100});
    float lo=1,hi=0;
    for(int i=0;i<48;i++){
        time+=pulse;tick(*s,journal,time,seq);
        lo=std::min(lo,s->clockTremolo(2));hi=std::max(hi,s->clockTremolo(2));
        s->render(audio.data(),128);
    }
    assert(lo<.01f&&hi>.99f);
    s->event({0x100,32,3});
    for(int i=0;i<6;i++){time+=pulse;tick(*s,journal,time,seq);}
    assert(s->byteWord(0)==1);
    // Clock may continue transmitting when stopped; never infer Start.
    journal.record(0xfc,0,0,time,++seq);s->timedEvent({0xfc,0,0},time);
    for(int i=0;i<5;i++){time+=pulse;tick(*s,journal,time,seq);}
    assert(!s->clockRunning()&&s->clockTremolo(2)==1&&s->bpmMilli()>0);
    s->panic();assert(!s->clockRunning());
    auto reopened=std::make_unique<Synth>();reopened->restoreClock(journal.producerSnapshot(),time);
    assert(!reopened->clockRunning()&&reopened->clockTremolo(2)==1);
    journal.record(0xf2,8,0,time,++seq);journal.record(0xfb,0,0,time,++seq);
    reopened->restoreClock(journal.producerSnapshot(),time);
    assert(reopened->clockRunning()&&std::abs(reopened->clockBarBeats()-2)<1e-8);
    // Cable disconnect: retain last transport intent, age tempo lock.
    reopened->restoreClock(journal.producerSnapshot(),time+2000000000LL);
    assert(reopened->clockRunning()&&reopened->bpmMilli()==0&&reopened->clockTremolo(2)==1);
    time+=2000000000LL;
    for(int i=0;i<4;i++){time+=pulse;tick(*reopened,journal,time,seq);}
    assert(reopened->clockRunning()&&reopened->bpmMilli()>0);
    // Separate clock lane stays ordered across a note queue reset.
    EventRing<4> notes,clocks;
    assert(notes.push({{0x90,60,100},time,++seq,0}));
    assert(clocks.push({{0xfc,0,0},time+1,++seq,0}));
    assert(clocks.push({{0xfb,0,0},time+2,++seq,0}));
    Timeline<4> notePending,clockPending;TimedEvent e;
    assert(notes.popUntil(notes.snapshotHead(),e));assert(notePending.push(e));
    unsigned limit=clocks.snapshotHead();
    while(clocks.popUntil(limit,e))assert(clockPending.push(e));
    notePending.clear();
    assert(clockPending.pop().event.status==0xfc);assert(clockPending.pop().event.status==0xfb);
    // Published recovery snapshot: explicit Reset wins, and is distinct from flush.
    journal.record(0xff,0,0,time,++seq);
    ClockSnapshot snap;uint64_t serial=0;assert(journal.trySnapshot(snap,serial)&&serial==seq);
    reopened->restoreClock(snap,time);assert(!reopened->clockRunning()&&reopened->bpmMilli()==0);
    std::cout<<"Transport continuity, restart, Stop, SPP and reconnect tests passed\n";
}
