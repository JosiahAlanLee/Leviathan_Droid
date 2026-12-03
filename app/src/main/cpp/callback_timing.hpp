#pragma once
#include <algorithm>
#include <array>
#include <atomic>
#include <cstdint>
#include <cstddef>
namespace ld {
// Single audio writer; reset only after stream stop. Bounded, no allocation.
class CallbackTiming {
    static constexpr std::array<uint64_t,10> durationEdges{125,250,500,1000,2000,4000,8000,16000,32000,64000};
    static constexpr std::array<uint64_t,10> loadEdges{100,250,500,750,900,1000,1250,1500,2000,4000};
    static_assert(std::atomic<uint64_t>::is_always_lock_free,"timing counters must be lock free");
    using Bins=std::array<std::atomic<uint64_t>,11>;
    Bins duration{},load{};
    static void add(Bins& bins,const std::array<uint64_t,10>& edges,uint64_t v){
        bins[std::lower_bound(edges.begin(),edges.end(),v)-edges.begin()].fetch_add(1,std::memory_order_relaxed);
    }
    static std::array<uint64_t,11> snapshot(const Bins& bins){
        std::array<uint64_t,11> a{};
        for(std::size_t i=0;i<a.size();++i)a[i]=bins[i].load(std::memory_order_relaxed);
        return a;
    }
    static uint64_t total(const std::array<uint64_t,11>& a){uint64_t n=0;for(auto v:a)n+=v;return n;}
    static int64_t percentile(const std::array<uint64_t,11>& a,const std::array<uint64_t,10>& edges,unsigned pct){
        const auto n=total(a);if(!n)return -1;
        const auto rank=(n/100)*pct+((n%100)*pct+99)/100;
        uint64_t sum=0;
        for(std::size_t i=0;i<a.size();++i){sum+=a[i];if(sum>=rank)return i<edges.size()?int64_t(edges[i]):-2;}
        return -1;
    }
public:
    CallbackTiming(){reset();}
    void reset(){for(auto& v:duration)v.store(0,std::memory_order_relaxed);for(auto& v:load)v.store(0,std::memory_order_relaxed);}
    // rawLoadPermille is finite and nonnegative (computed from elapsed, rate, frames).
    void record(uint64_t elapsedNs,double rawLoadPermille){
        add(duration,durationEdges,elapsedNs/1000+(elapsedNs%1000!=0));
        const auto capped=std::clamp(rawLoadPermille,0.,4001.);
        auto rounded=uint64_t(capped);if(double(rounded)<capped)++rounded;
        add(load,loadEdges,rounded);
    }
    // Approximate concurrent snapshot, conservative upper bin limits.
    // -1 empty, -2 overflow. No retries; readers run outside audio callback.
    std::array<int64_t,6> summary()const{
        auto d=snapshot(duration),l=snapshot(load);
        return {int64_t(total(d)),int64_t(total(l)),percentile(d,durationEdges,95),percentile(d,durationEdges,99),percentile(l,loadEdges,95),percentile(l,loadEdges,99)};
    }
};
}
