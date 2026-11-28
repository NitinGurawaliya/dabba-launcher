# Third-party notices

## Unbloat-Your-TV (theme ideas)
The **Holo Ring** and **Liquid Glass** themes are adapted from
[imsks/Unbloat-Your-TV](https://github.com/imsks/Unbloat-Your-TV).

```
MIT License

Copyright (c) 2026 Sachin Kumar Shukla

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

## Fonts
`assets/fonts/Orbitron.ttf` and `assets/fonts/ShareTechMono.ttf` are under the SIL Open Font
License 1.1; the full texts are next to them (`OFL-Orbitron.txt`, `OFL-ShareTechMono.txt`).

## Party-mode dancers (`assets/dancers/`)
Pre-rendered greyscale frames:
- **pip**, **kiko3d**, **bolt**: original characters made for this project (MIT, as above).
- **robot**: rendered from *RobotExpressive* by Tomás Laulhé (CC0), from the three.js examples.
- **samba**: rendered from *Samba Dancing* in the three.js examples (an Adobe Mixamo character and
  animation). The source model is not included in this repo; `tools/dance-render/fetch-libs.ps1`
  downloads it from the three.js repository when you want to re-render.

## three.js
The dance renderer (`tools/dance-render`) and `scene3d` use [three.js](https://threejs.org) (MIT,
Copyright 2010-2023 three.js authors). It is downloaded, not stored here.

## Android SDK / JDK
`setup-build-tools.ps1` downloads the Android SDK (Android Software Development Kit License) and
Eclipse Temurin JDK 17 (GPLv2 with Classpath Exception). They are not part of this repo.
