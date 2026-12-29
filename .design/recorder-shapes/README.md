# Recorder hero geometry

User sources from 2026-12-09: E:/01.svg through E:/05.svg, preserved unchanged here.

Current implementation: RecorderHeroArtwork.kt draws the first four original paths and colors with Compose Canvas. Origins match the 342x210 composition: 01 (120,12.881113), 02 (120.28487,30.78772), 03 (0,38), 04 (61,168.96849). 04 keeps its SVG shadow, clipped to the main body.

05.svg is retained only as a historical reference. It has been replaced at user request by FlowingBlob.kt, a direct translation of the supplied JavaScript: base radius 110; five independent Gaussian bumps; drift frequency 10.6-11.1 times 0.15; amplitude frequency 5.3-5.6; random phase; widths 0.35-0.50; 100 points; angle wrapped via atan2(sin(d),cos(d)); fill opacity 0.9. Parameters are generated once. Time advances only when recording and visible, and freezes on pause.

The 400x400 procedural geometry maps at x=0.36 and y=0.3888 around (266.0658,141.30493), preserving a slightly taller silhouette. The microphone stays upright and fixed at the same center.

On start/resume, the lower hill starts at x=39 (22 units left of its original x=61) and shifts right 72 design units, rear layers shift left 24/16 units, using a 320ms non-linear ease; pause returns them to rest. Card dimensions never change. Starting recording stays on the home page, a subsequent tap opens recording details.

No dependencies or raster assets added.

## Latest algorithm update (2026-12-09)

Supersedes the five random drifting bumps: base=110, N=7 uniformly spaced fixed centers, common width=.30, frequencies 10.4+(i%3)*.08, phases i/7*2*pi, amplitude 34+6*sin(t*frequency+phase), 200 samples. Shapes rotate clockwise over 10 seconds with CSS ease (.25,.1,.25,1). Home backing and both live-detail layers share this geometry. Pause freezes both clocks and fades the colors; resume continues. No runtime dependency added.
