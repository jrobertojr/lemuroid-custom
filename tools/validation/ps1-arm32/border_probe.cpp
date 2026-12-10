// Regression for the exact helper compiled into the candidate. No player data.
#include "software_framebuffer_border.h"
#include <cstdio>
#include <vector>
int main() {
  unsigned cases = 0;
  for (unsigned pixel : {2u, 4u}) for (unsigned left : {0u, 3u})
  for (unsigned right : {0u, 2u}) for (unsigned top : {0u, 2u})
  for (unsigned bottom : {0u, 3u}) for (unsigned pad : {0u, 8u}) {
    const unsigned width=11, height=7, rowbytes=(left+width+right)*pixel;
    const unsigned pitch=rowbytes+pad, rows=top+height+bottom, guard=64;
    std::vector<uint8_t> data(guard+pitch*rows+guard, 0xA5);
    ClearSoftwareFramebufferBorders(data.data()+guard,pitch,pixel,left,right,top,bottom,width,height);
    for (unsigned i=0; i<data.size(); ++i) {
      uint8_t expected=0xA5;
      if (i>=guard && i<guard+pitch*rows) {
        const auto y=(i-guard)/pitch, x=(i-guard)%pitch;
        if (x<rowbytes && (y<top || y>=top+height || x<left*pixel || x>=(left+width)*pixel)) expected=0;
      }
      if (data[i]!=expected) { std::fprintf(stderr,"border mismatch case%u byte%u\n",cases,i); return 1; }
    }
    ++cases;
  }
  std::printf("BORDER PASS %u cases; active pixels, pitch padding and guards preserved\n",cases);
}
