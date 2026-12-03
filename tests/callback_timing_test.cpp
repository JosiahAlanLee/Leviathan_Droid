#include "../app/src/main/cpp/callback_timing.hpp"
#include <cassert>
#include <iostream>
#include <limits>
int main(){
    ld::CallbackTiming t;
    assert((t.summary()==std::array<int64_t,6>{0,0,-1,-1,-1,-1}));
    for(int i=0;i<95;i++)t.record(125000,100.);
    for(int i=0;i<4;i++)t.record(2000000,1000.);
    t.record(64000001,4000.1);
    assert((t.summary()==std::array<int64_t,6>{100,100,125,2000,100,1000}));
    t.reset();t.record(125001,1000.01);
    assert((t.summary()==std::array<int64_t,6>{1,1,250,250,1250,1250}));
    t.reset();t.record(std::numeric_limits<uint64_t>::max(),1.e20);
    assert((t.summary()==std::array<int64_t,6>{1,1,-2,-2,-2,-2}));
    t.reset();assert((t.summary()==std::array<int64_t,6>{0,0,-1,-1,-1,-1}));
    std::cout<<"Callback timing histogram tests passed\n";
}
