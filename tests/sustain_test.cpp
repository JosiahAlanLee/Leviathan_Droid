// Fails without assertions enabled, so never build this one with NDEBUG.
#include "../app/src/main/cpp/synth.hpp"
#include <cassert>
#include <iostream>
#include <memory>
namespace {
std::unique_ptr<ld::Synth> synth;
void send(int s,int a,int b){synth->event({s,a,b});}
void run(float seconds){
    float out[512];
    for(int n=int(seconds*48000/256)+1;n>0;n--)synth->render(out,256);
}
int voices(){int n=0;for(int c:synth->activeEngineCounts())n+=c;return n;}
void fresh(){synth=std::make_unique<ld::Synth>(48000);}
}
int main(){
    // Released notes ring while the pedal is down and stop when it lifts.
    fresh();send(0xb0,64,127);
    for(int n:{60,64,67}){send(0x90,n,100);send(0x80,n,0);}
    run(2);assert(voices()==3);
    send(0xb0,64,0);run(2);assert(voices()==0);

    // Without the pedal nothing changes, and a key still down outlives it.
    fresh();send(0x90,60,100);send(0x80,60,0);run(2);assert(voices()==0);
    send(0xb0,64,127);send(0x90,60,100);send(0x90,64,100);send(0x80,60,0);
    send(0xb0,64,63);run(2);assert(voices()==1);
    send(0x80,64,0);run(2);assert(voices()==0);

    // The pedal belongs to its own part.
    fresh();send(0xb1,64,127);send(0x90,60,100);send(0x80,60,0);
    send(0x91,60,100);send(0x81,60,0);run(2);assert(voices()==1);

    // Restriking a pedalled note keeps one voice, and its key still works.
    fresh();send(0xb0,64,127);
    for(int i=0;i<6;i++){send(0x90,60,100);send(0x80,60,0);run(.1f);}
    run(2);assert(voices()==1);
    send(0x90,60,100);send(0xb0,64,0);run(2);assert(voices()==1);
    send(0x80,60,0);run(2);assert(voices()==0);

    // A ninth note takes a pedalled voice, not the older key still held.
    fresh();send(0xb0,64,127);send(0x90,40,100);
    for(int n=60;n<67;n++){send(0x90,n,100);send(0x80,n,0);}
    send(0x90,80,100);send(0xb0,64,0);run(2);assert(voices()==2);

    // Everything that silences or resets also forgets the pedal.
    for(int stop:{120,121,123,0}){
        fresh();send(0xb0,64,127);send(0x90,60,100);send(0x80,60,0);run(.1f);
        if(stop)send(0xb0,stop,0);else synth->panic();
        run(2);assert(voices()==0);
        if(stop==121||stop==0){send(0x90,60,100);send(0x80,60,0);run(2);assert(voices()==0);}
    }
    fresh();send(0xb0,64,127);send(0x90,60,100);send(0xfc,0,0);
    send(0x90,60,100);send(0x80,60,0);run(2);assert(voices()==0);
    std::cout<<"Sustain pedal tests passed\n";
}
