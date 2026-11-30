#include "../app/src/main/cpp/synth.hpp"
#include <chrono>
#include <iostream>
#include <iomanip>
#include <memory>
#include <vector>
#include <cmath>
#include <cassert>
int main(){
    constexpr int rate=48000,block=256,blocks=188;
    std::vector<float> out(block*2);
    for(int engine=0;engine<7;engine++){
        int sources=engine==6?10:1;
        for(int source=0;source<sources;source++){
            auto s=std::make_unique<ld::Synth>(rate);
            // Prime a memory bank with audible material for both memory sources.
            if(engine==6&&(source==7||source==8)){
                s->event({0x100,38,1});s->event({0x90,48,100});
                for(int j=0;j<100;j++)s->render(out.data(),block);
                s->event({0x100,38,0});s->panic();
            }
            for(int c=0;c<4;c++){
                s->event({0xc0|c,engine,0});s->event({0x100|c,9,source});
                if(engine==6&&(source==7||source==8))s->event({0x100|c,39,0});
                for(int n=0;n<8;n++)s->event({0x90|c,40+c*4+n,90});
            }
            for(int j=0;j<8;j++)s->render(out.data(),block);
            auto counts=s->activeEngineCounts();assert(counts[engine]==32);
            auto start=std::chrono::steady_clock::now();
            for(int j=0;j<blocks;j++)s->render(out.data(),block);
            auto end=std::chrono::steady_clock::now();
            for(float v:out)assert(std::isfinite(v)&&std::abs(v)<=.80001f);
            double sec=std::chrono::duration<double>(end-start).count();
            std::cout<<"Engine "<<engine<<" source "<<source<<": "<<std::fixed<<std::setprecision(2)
                     <<(100*sec*rate/(blocks*block))<<"% realtime budget (host, 32 voices)\n";
        }
    }
}
