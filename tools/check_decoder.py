"""Comprova el decodificador (mateixa lògica que Protocol.kt) amb un registre btsnoop.
Ús: python3 -I check_decoder.py btsnoop_hci.log
"""
import struct, sys

def frames_from_log(path):
    d = open(path, 'rb').read()
    off = 16
    stream = b''
    out = []
    while off + 24 <= len(d):
        o, i, f, dr, ts = struct.unpack('>IIIIq', d[off:off + 24]); off += 24
        p = d[off:off + i]; off += i
        if p[0] == 2 and len(p) > 12 and struct.unpack('<H', p[7:9])[0] == 4 and p[9] == 0x1b:
            stream += p[12:]
            while True:
                j = stream.find(b'SZHY')
                if j < 0: stream = stream[-3:]; break
                stream = stream[j:]
                if len(stream) < 10: break
                L = int.from_bytes(stream[5:9], 'little')
                if L < 11 or L > 512: stream = stream[1:]; continue
                if len(stream) < L: break
                fr, stream = stream[:L], stream[L:]
                if (sum(fr[:-1]) & 255) == fr[-1]:
                    out.append(fr)
    return out

def decode(fr):
    if fr[4] != 2 or fr[9] != 1 or len(fr) < 36: return None
    soc = fr[24]; odo = (fr[30] | fr[31] << 8) / 10
    temps = [(fr[i] - 40) if 0x20 <= fr[i] <= 0x90 else None for i in (10, 11, 15, 16, 17, 18)]
    return soc, odo, temps

if __name__ == '__main__':
    seen = []
    for fr in frames_from_log(sys.argv[1]):
        r = decode(fr)
        if r and (not seen or seen[-1] != r): seen.append(r)
    for r in seen: print(r)
    print(len(seen), 'estats diferents')
