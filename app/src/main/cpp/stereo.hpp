#pragma once
#include <algorithm>
#include <array>
#include <cmath>
#include <cstdint>
namespace ld {
// 0=left, 50=center, 100=right. Four seven-bit positions and mono flag.
constexpr uint32_t centeredStereo=50u|(50u<<7)|(50u<<14)|(50u<<21);
constexpr uint32_t monoMonitorFlag=1u<<28;
struct StereoGains { float left=.5f,right=.5f; };
// Constant power normalized to the previous centered gain (.5 per side).
inline StereoGains stereoGains(int pan){
    pan=std::clamp(pan,0,100);
    if(pan==50)return {};
    return {std::sqrt(float(100-pan)*.005f),std::sqrt(float(pan)*.005f)};
}
inline uint32_t packStereo(int a,int b,int c,int d,bool mono){
    return uint32_t(std::clamp(a,0,100))|
        (uint32_t(std::clamp(b,0,100))<<7)|
        (uint32_t(std::clamp(c,0,100))<<14)|
        (uint32_t(std::clamp(d,0,100))<<21)|(mono?monoMonitorFlag:0u);
}
inline std::array<StereoGains,4> stereoMix(uint32_t word){
    std::array<StereoGains,4> gains{};
    if(!(word&monoMonitorFlag))
        for(int p=0;p<4;++p)gains[p]=stereoGains(int((word>>(7*p))&127u));
    return gains;
}
}
