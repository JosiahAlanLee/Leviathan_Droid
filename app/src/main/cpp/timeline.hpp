#pragma once
#include <algorithm>
#include <array>
#include <cstdint>
#include <cmath>
#include "synth.hpp"
namespace ld {
struct TimedEvent { Event event{}; int64_t ns=0; uint64_t seq=0; unsigned generation=0; };
template<size_t N> class Timeline {
    std::array<TimedEvent,N> items{};
    size_t used=0;
    static bool later(const TimedEvent&a,const TimedEvent&b){
        return a.ns>b.ns || (a.ns==b.ns && a.seq>b.seq);
    }
public:
    bool push(TimedEvent e){
        if(used==N)return false;
        items[used++]=e;std::push_heap(items.begin(),items.begin()+used,later);return true;
    }
    bool empty() const{return used==0;}
    const TimedEvent& top() const{return items[0];}
    TimedEvent pop(){std::pop_heap(items.begin(),items.begin()+used,later);return items[--used];}
    void clear(){used=0;}
};
inline int frameOffset(int64_t ns,int64_t blockStart,int rate,int frames){
    if(ns<=blockStart)return 0;
    const double n=double(ns-blockStart)*double(rate)/1.e9;
    return n>=frames?frames:static_cast<int>(std::ceil(n));
}
}
