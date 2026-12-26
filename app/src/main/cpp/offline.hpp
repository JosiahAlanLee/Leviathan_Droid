#pragma once
#include "output.hpp"
#include "synth.hpp"
#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <string>
#include <utility>
#include <vector>

namespace ld {
using Performance = std::array<std::array<int, parameterCount>, 4>;

struct ScoreEvent {
    uint64_t tick=0, order=0;
    Event event{};
};
struct TempoEvent {
    uint64_t tick=0, order=0;
    uint32_t microseconds=500000;
};
struct Score {
    uint16_t division=480;
    std::vector<ScoreEvent> events;
    std::vector<TempoEvent> tempos;
};

inline bool offlineError(std::string& error, const char* message) {
    error=message;
    return false;
}

inline uint32_t performanceCrc(const uint8_t* data, size_t size) {
    uint32_t crc=0xffffffffu;
    for(size_t i=0;i<size;i++) {
        crc^=data[i];
        for(int bit=0;bit<8;bit++)
            crc=(crc>>1)^(0xedb88320u&(0u-(crc&1u)));
    }
    return ~crc;
}

// Legacy, data-only LDP1 schemas. Hybrid Venom sidecars are deliberately not
// interpreted by the offline synthesizer.
inline bool decodePerformance(const std::vector<uint8_t>& raw, Performance& out,
                              std::string& error) {
    if(raw.size()<10 || raw[0]!='L' || raw[1]!='D' || raw[2]!='P' || raw[3]!='1')
        return offlineError(error,"not an LDP1 performance");
    const int schema=raw[4], count=raw[5];
    const int expected=schema==1?25:schema==2?36:schema==3?37:
                       schema==4?38:schema==5?43:schema==6?44:schema==8?48:0;
    if(expected==0 || count!=expected)
        return offlineError(error,"unsupported LDP1 schema");
    if(raw.size()!=size_t(10+4*count))
        return offlineError(error,"wrong LDP1 length");
    const size_t crcAt=raw.size()-4;
    const uint32_t expectedCrc=uint32_t(raw[crcAt])|
        (uint32_t(raw[crcAt+1])<<8)|(uint32_t(raw[crcAt+2])<<16)|
        (uint32_t(raw[crcAt+3])<<24);
    if(performanceCrc(raw.data(),crcAt)!=expectedCrc)
        return offlineError(error,"LDP1 checksum mismatch");
    for(auto& part:out) part=Program{}.v;
    for(int part=0;part<4;part++) for(int k=0;k<count;k++) {
        const int value=raw[6+part*count+k];
        if(value>Program::maximum(k))
            return offlineError(error,"invalid LDP1 parameter");
        out[part][k]=value;
    }
    error.clear();
    return true;
}

inline void applyPerformance(Synth& synth, const Performance& performance) {
    synth.panic();
    synth.resetClock();
    synth.setScopeCollection(false);
    for(int ch=0;ch<4;ch++) {
        synth.event({0xc0|ch,performance[ch][0],0});
        constexpr int controls[5]={0,16,17,18,7};
        for(int k=1;k<5;k++)
            synth.event({0xb0|ch,controls[k],performance[ch][k]});
        for(int k=5;k<parameterCount;k++)
            synth.event({0x100|ch,k,performance[ch][k]});
        synth.event({0xe0|ch,0,64});
    }
}

struct OfflineReader {
    const uint8_t* data;
    size_t size, pos=0;
    bool ok=true;
    OfflineReader(const uint8_t* bytes,size_t count):data(bytes),size(count){}
    uint8_t u8() {
        if(pos>=size) { ok=false; return 0; }
        return data[pos++];
    }
    uint16_t u16() {
        const uint16_t a=u8(), b=u8();
        return uint16_t((a<<8)|b);
    }
    uint32_t u32() {
        const uint32_t a=u8(), b=u8(), c=u8(), d=u8();
        return (a<<24)|(b<<16)|(c<<8)|d;
    }
    uint32_t varint() {
        uint32_t value=0;
        for(int i=0;i<4;i++) {
            const uint8_t byte=u8();
            if(!ok) return 0;
            value=(value<<7)|(byte&0x7f);
            if((byte&0x80)==0) return value;
        }
        ok=false;
        return 0;
    }
    bool skip(size_t count) {
        if(!ok || count>size-pos) { ok=false; return false; }
        pos+=count;
        return true;
    }
};

inline bool offlineTag(OfflineReader& reader, const char* expected) {
    for(int i=0;i<4;i++) if(reader.u8()!=uint8_t(expected[i])) return false;
    return reader.ok;
}

// Parse a bounded standard MIDI file. Format 0 and 1, PPQN timing, running
// status, tempo meta events, channel messages, SysEx and realtime are supported.
inline bool decodeScore(const std::vector<uint8_t>& raw, Score& score,
                        std::string& error) {
    OfflineReader reader(raw.data(),raw.size());
    if(!offlineTag(reader,"MThd") || reader.u32()!=6)
        return offlineError(error,"invalid MIDI header");
    const uint16_t format=reader.u16(), tracks=reader.u16(), division=reader.u16();
    if(format>1 || tracks==0 || (format==0 && tracks!=1) || division==0 ||
       (division&0x8000))
        return offlineError(error,"unsupported MIDI format or division");
    score=Score{};
    score.division=division;
    uint64_t order=0;
    for(uint16_t index=0;index<tracks;index++) {
        if(!offlineTag(reader,"MTrk"))
            return offlineError(error,"missing MIDI track");
        const uint32_t length=reader.u32();
        if(!reader.ok || length>reader.size-reader.pos)
            return offlineError(error,"truncated MIDI track");
        OfflineReader track(raw.data()+reader.pos,length);
        reader.skip(length);
        uint64_t tick=0;
        uint8_t running=0;
        while(track.pos<track.size && track.ok) {
            const uint32_t delta=track.varint();
            if(!track.ok || UINT64_MAX-tick<delta)
                return offlineError(error,"invalid MIDI delta time");
            tick+=delta;
            uint8_t status=track.u8();
            if(!track.ok) break;
            if(status<0x80) {
                if(running==0) return offlineError(error,"missing MIDI running status");
                track.pos--;
                status=running;
            } else if(status<0xf0) {
                running=status;
            } else if(status==0xf0 || status==0xf7 || status==0xff) {
                running=0;
            }
            if(status==0xff) {
                const uint8_t type=track.u8();
                const uint32_t size=track.varint();
                if(!track.ok || size>track.size-track.pos)
                    return offlineError(error,"truncated MIDI meta event");
                if(type==0x51) {
                    if(size!=3) return offlineError(error,"invalid MIDI tempo");
                    const size_t at=track.pos;
                    const uint32_t microseconds=(uint32_t(track.data[at])<<16)|
                        (uint32_t(track.data[at+1])<<8)|track.data[at+2];
                    if(microseconds==0) return offlineError(error,"zero MIDI tempo");
                    score.tempos.push_back({tick,order++,microseconds});
                }
                track.skip(size);
                continue;
            }
            if(status==0xf0 || status==0xf7) {
                const uint32_t size=track.varint();
                track.skip(size);
                if(!track.ok) return offlineError(error,"truncated MIDI SysEx event");
                continue;
            }
            if(status>=0xf8) {
                score.events.push_back({tick,order++,{status,0,0}});
                continue;
            }
            if(status>=0xf0)
                return offlineError(error,"unsupported MIDI system-common event");
            const int op=status&0xf0;
            const int needed=(op==0xc0 || op==0xd0)?1:2;
            const int a=track.u8(), b=needed==2?track.u8():0;
            if(!track.ok || a>127 || b>127)
                return offlineError(error,"invalid MIDI channel event");
            score.events.push_back({tick,order++,{status,a,b}});
        }
        if(!track.ok) return offlineError(error,"truncated MIDI event");
    }
    if(!reader.ok || reader.pos!=raw.size())
        return offlineError(error,"trailing or truncated MIDI data");
    const auto byOrder=[](const auto& a,const auto& b) {
        return a.tick<b.tick || (a.tick==b.tick && a.order<b.order);
    };
    std::sort(score.events.begin(),score.events.end(),byOrder);
    std::sort(score.tempos.begin(),score.tempos.end(),byOrder);
    error.clear();
    return true;
}

// Render at most two minutes of interleaved stereo PCM16. The same native
// Synth used by the app supplies all oscillator, envelope and mix behavior.
inline bool renderScore(const Performance& performance, const Score& score,
                        int rate, double tailSeconds, std::vector<int16_t>& out,
                        std::string& error) {
    if(rate<8000 || rate>192000)
        return offlineError(error,"sample rate must be 8000..192000 Hz");
    if(score.division==0)
        return offlineError(error,"MIDI division must be nonzero");
    if(!std::isfinite(tailSeconds) || tailSeconds<0 || tailSeconds>120)
        return offlineError(error,"tail must be 0..120 seconds");
    const uint64_t maxFrames=uint64_t(rate)*120;
    std::vector<uint64_t> frames(score.events.size());
    size_t tempoIndex=0;
    uint64_t previousTick=0;
    uint32_t microseconds=500000;
    long double elapsed=0;
    for(size_t i=0;i<score.events.size();i++) {
        const uint64_t tick=score.events[i].tick;
        while(tempoIndex<score.tempos.size() && score.tempos[tempoIndex].tick<=tick) {
            const auto& change=score.tempos[tempoIndex++];
            if(change.tick<previousTick)
                return offlineError(error,"unordered MIDI tempo map");
            elapsed+=static_cast<long double>(change.tick-previousTick)*microseconds/
                (static_cast<long double>(score.division)*1000000.0L);
            previousTick=change.tick;
            microseconds=change.microseconds;
        }
        const long double seconds=elapsed+static_cast<long double>(tick-previousTick)*microseconds/
            (static_cast<long double>(score.division)*1000000.0L);
        const long double frame=seconds*rate;
        if(frame>maxFrames)
            return offlineError(error,"MIDI event exceeds the two-minute render limit");
        frames[i]=uint64_t(std::llround(frame));
    }
    const uint64_t lastFrame=frames.empty()?0:frames.back();
    const long double total=static_cast<long double>(lastFrame)+std::llround(tailSeconds*rate)+1.0L;
    if(total>maxFrames)
        return offlineError(error,"render exceeds the two-minute limit");
    const uint64_t totalFrames=uint64_t(total);
    std::vector<int16_t> rendered;
    rendered.reserve(size_t(totalFrames*2));
    Synth synth{float(rate)};
    applyPerformance(synth,performance);
    std::array<float,512> buffer{};
    size_t next=0;
    uint64_t cursor=0;
    while(cursor<totalFrames) {
        while(next<score.events.size() && frames[next]<=cursor) {
            const int64_t ns=int64_t(static_cast<long double>(frames[next])*1000000000.0L/rate);
            synth.timedEvent(score.events[next].event,ns);
            next++;
        }
        const uint64_t nextFrame=next<score.events.size()?frames[next]:totalFrames;
        const uint64_t blockEnd=std::min(totalFrames,std::max(cursor+1,nextFrame));
        const int count=int(std::min<uint64_t>(256,blockEnd-cursor));
        synth.render(buffer.data(),count);
        for(int i=0;i<count*2;i++) rendered.push_back(pcm16(buffer[i]));
        cursor+=count;
    }
    out=std::move(rendered);
    error.clear();
    return true;
}

inline void appendU16(std::vector<uint8_t>& out, uint16_t value) {
    out.push_back(uint8_t(value));
    out.push_back(uint8_t(value>>8));
}
inline void appendU32(std::vector<uint8_t>& out, uint32_t value) {
    out.push_back(uint8_t(value));
    out.push_back(uint8_t(value>>8));
    out.push_back(uint8_t(value>>16));
    out.push_back(uint8_t(value>>24));
}
inline void appendTag(std::vector<uint8_t>& out, const char* tag) {
    for(int i=0;i<4;i++) out.push_back(uint8_t(tag[i]));
}

inline bool encodeWav(const std::vector<int16_t>& pcm, int rate,
                      std::vector<uint8_t>& out, std::string& error) {
    if((pcm.size()&1) || rate<=0)
        return offlineError(error,"invalid PCM16 stereo input");
    const uint64_t bytes=uint64_t(pcm.size())*2;
    if(bytes>0xffffffffu-36)
        return offlineError(error,"WAV output is too large");
    out.clear();
    out.reserve(size_t(44+bytes));
    appendTag(out,"RIFF"); appendU32(out,uint32_t(36+bytes)); appendTag(out,"WAVE");
    appendTag(out,"fmt "); appendU32(out,16); appendU16(out,1); appendU16(out,2);
    appendU32(out,uint32_t(rate)); appendU32(out,uint32_t(rate*4));
    appendU16(out,4); appendU16(out,16); appendTag(out,"data");
    appendU32(out,uint32_t(bytes));
    for(const int16_t sample:pcm) appendU16(out,uint16_t(sample));
    error.clear();
    return true;
}
}
