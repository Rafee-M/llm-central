# Third-party notices

LLM Central is free software (see `LICENSE`). It includes the following material from other projects.

The app icon, `artwork/icon.svg` and every icon file made from it by `tools/icon`, is the project owner's own artwork, under the same licence as the app.

## Material Icons (Google)

Files: `app/src/main/res/drawable/ic_close.xml`, `ic_content_copy.xml`, `ic_delete_sweep.xml`, `ic_desktop.xml`,
`ic_desktop_on.xml`, `ic_filter_list.xml`, `ic_format_size.xml`, `ic_fullscreen.xml`, `ic_keyboard_arrow_down.xml`,
`ic_keyboard_arrow_up.xml`, `ic_open_in_new.xml`, `ic_refresh.xml`, `ic_search.xml`, `ic_settings.xml`, `ic_share.xml`
(each file names its icon), and the Material icons drawn inline in the app's own pages (`assets/*.html`).

Source: [Material Icons](https://github.com/google/material-design-icons) by Google, released under the
**Apache License 2.0** (https://www.apache.org/licenses/LICENSE-2.0). Used as published, coloured by the app's theme.

## Provider logo: duck.ai (DuckDuckGo)

File: `app/src/main/res/drawable/ic_logo_duck.xml`, and the same shape in `app/src/main/assets/lib/provider_logos.js`
(`PATHS`, original path).

Source: [Simple Icons](https://simpleicons.org) 16.33.0 (`simple-icons` npm package, file `icons/duckduckgo.svg`),
released under **CC0 1.0 Universal** (public domain dedication; no attribution required, credited here anyway).
For Android the path was rewritten without arcs (same shape, 3 decimals) and split into three paths.

The logo is a trademark of DuckDuckGo. LLM Central uses it only to show that an account is duck.ai, DuckDuckGo's
chat service; it is not affiliated with or endorsed by DuckDuckGo.

## Lumo logo

File: `app/src/main/res/drawable/ic_logo_lumo.xml` and the same shape in `app/src/main/assets/lib/provider_logos.js` (`PATHS.lumo`).

Source: Proton's Lumo cat icon, [ProtonMail/WebClients](https://github.com/ProtonMail/WebClients) commit `9d46a79`,
`packages/styles/assets/img/lumo/lumo-cat-icon.svg` (Lumo's cat with its padlock bell), licensed GPL-3.0 (the licence of
LLM Central too), Copyright (c) Proton AG. Changed for the badge: one colour (ears and head as one outline, eye whites cut
out, pupils kept, the collar left as a gap, the bell 1.5× larger with its keyhole cut out), centred and scaled, path
rewritten without arcs. Lumo is a trademark of Proton AG. LLM Central uses it only to show that an account is Lumo; it
is not affiliated with or endorsed by Proton.

## Provider logos (ChatGPT, Claude, DeepSeek, Z.ai, Gemini, Venice, Brave)

Files: `app/src/main/res/drawable/ic_logo_chatgpt.xml`, `ic_logo_claude.xml`, `ic_logo_deepseek.xml`,
`ic_logo_zai.xml`, `ic_logo_gemini.xml`, `ic_logo_venice.xml`, `ic_logo_brave.xml`, and the same shapes in `app/src/main/assets/lib/provider_logos.js` (`PATHS`, original
paths).

Source: [Lobe Icons](https://github.com/lobehub/lobe-icons) 1.95.1 (`@lobehub/icons-static-svg`,
files `icons/openai.svg`, `icons/claude.svg`, `icons/deepseek.svg`, `icons/zai.svg`, `icons/gemini.svg`, `icons/venice.svg`, `icons/brave.svg`). For Android the path data
was rewritten without arcs, in relative commands (same shapes), so Android's vector reader handles it.

The logos are trademarks of their owners (OpenAI, Anthropic, DeepSeek, Z.ai / Zhipu AI, Google, Venice.ai, Brave Software). LLM Central uses them only to
show which service an account belongs to; it is not affiliated with or endorsed by these companies.

```
MIT License

Copyright (c) 2023 LobeHub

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

## Tracker list (`app/src/main/assets/trackers.txt`)
A list of host names and address prefixes (facts, not copied rule text). Built from the owner's uBlock Origin logs
and the app's own request log, cross-checked against EasyPrivacy (https://easylist.to, GPL-3.0-or-later /
CC BY-SA 3.0), uBlock filters – Privacy (https://github.com/uBlockOrigin/uAssets, GPL-3.0) and Peter Lowe's list
(https://pgl.yoyo.org/adservers/). One host (`hif-dliq.deepseek.com`) comes from AI Hub's measured data,
https://github.com/SilentCoderHere/aihub-config-data (MIT). Thanks to all of them.

## Intro title font (Google Sans Medium)

Embedded (base64, 2.8 KB) in `app/src/main/assets/intro.html`, used only for the titles of the first-start intro (made by `tools/intro-font/subset.py`). Source: `@fontsource/google-sans` 5.3.2 (`files/google-sans-latin-500-normal.woff2`), cut down
with fontTools 4.69.1 (`tools/intro-font/subset.py`, 2026-12-11) to the 23 letters of those titles (the font's name table, with its copyright, is
kept). Copyright 2025 The Google Sans Project Authors (github.com/googlefonts/googlesans), licensed under the SIL Open
Font License 1.1:

```
Copyright 2017 Google, Inc. All Rights Reserved. GoogleSans-Italic[GRAD,opsz,wght].ttf: Copyright 2017 Google, Inc. All Rights Reserved.

This Font Software is licensed under the SIL Open Font License, Version 1.1.
This license is copied below, and is also available with a FAQ at:
http://scripts.sil.org/OFL


-----------------------------------------------------------
SIL OPEN FONT LICENSE Version 1.1 - 26 February 2007
-----------------------------------------------------------

PREAMBLE
The goals of the Open Font License (OFL) are to stimulate worldwide
development of collaborative font projects, to support the font creation
efforts of academic and linguistic communities, and to provide a free and
open framework in which fonts may be shared and improved in partnership
with others.

The OFL allows the licensed fonts to be used, studied, modified and
redistributed freely as long as they are not sold by themselves. The
fonts, including any derivative works, can be bundled, embedded,
redistributed and/or sold with any software provided that any reserved
names are not used by derivative works. The fonts and derivatives,
however, cannot be released under any other type of license. The
requirement for fonts to remain under this license does not apply
to any document created using the fonts or their derivatives.

DEFINITIONS
"Font Software" refers to the set of files released by the Copyright
Holder(s) under this license and clearly marked as such. This may
include source files, build scripts and documentation.

"Reserved Font Name" refers to any names specified as such after the
copyright statement(s).

"Original Version" refers to the collection of Font Software components as
distributed by the Copyright Holder(s).

"Modified Version" refers to any derivative made by adding to, deleting,
or substituting -- in part or in whole -- any of the components of the
Original Version, by changing formats or by porting the Font Software to a
new environment.

"Author" refers to any designer, engineer, programmer, technical
writer or other person who contributed to the Font Software.

PERMISSION & CONDITIONS
Permission is hereby granted, free of charge, to any person obtaining
a copy of the Font Software, to use, study, copy, merge, embed, modify,
redistribute, and sell modified and unmodified copies of the Font
Software, subject to the following conditions:

1) Neither the Font Software nor any of its individual components,
in Original or Modified Versions, may be sold by itself.

2) Original or Modified Versions of the Font Software may be bundled,
redistributed and/or sold with any software, provided that each copy
contains the above copyright notice and this license. These can be
included either as stand-alone text files, human-readable headers or
in the appropriate machine-readable metadata fields within text or
binary files as long as those fields can be easily viewed by the user.

3) No Modified Version of the Font Software may use the Reserved Font
Name(s) unless explicit written permission is granted by the corresponding
Copyright Holder. This restriction only applies to the primary font name as
presented to the users.

4) The name(s) of the Copyright Holder(s) or the Author(s) of the Font
Software shall not be used to promote, endorse or advertise any
Modified Version, except to acknowledge the contribution(s) of the
Copyright Holder(s) and the Author(s) or with their explicit written
permission.

5) The Font Software, modified or unmodified, in part or in whole,
must be distributed entirely under this license, and must not be
distributed under any other license. The requirement for fonts to
remain under this license does not apply to any document created
using the Font Software.

TERMINATION
This license becomes null and void if any of the above conditions are
not met.

DISCLAIMER
THE FONT SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO ANY WARRANTIES OF
MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT
OF COPYRIGHT, PATENT, TRADEMARK, OR OTHER RIGHT. IN NO EVENT SHALL THE
COPYRIGHT HOLDER BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
INCLUDING ANY GENERAL, SPECIAL, INDIRECT, INCIDENTAL, OR CONSEQUENTIAL
DAMAGES, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
FROM, OUT OF THE USE OR INABILITY TO USE THE FONT SOFTWARE OR FROM
OTHER DEALINGS IN THE FONT SOFTWARE.
```
