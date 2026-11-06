# Third-party notices

LLM Central is free software (see `LICENSE`). It includes the following material from other projects.

The app icon, `artwork/icon.svg` and every icon file made from it by `tools/icon`, is the project owner's own artwork, under the same licence as the app.

## Provider logo: duck.ai (DuckDuckGo)

File: `app/src/main/res/drawable/ic_logo_duck.xml`, and the same shape in `app/src/main/assets/settings.html`
(`LOGOS`, original path).

Source: [Simple Icons](https://simpleicons.org) 16.33.0 (`simple-icons` npm package, file `icons/duckduckgo.svg`),
released under **CC0 1.0 Universal** (public domain dedication; no attribution required, credited here anyway).
For Android the path was rewritten without arcs (same shape, 3 decimals) and split into three paths.

The logo is a trademark of DuckDuckGo. LLM Central uses it only to show that an account is duck.ai, DuckDuckGo's
chat service; it is not affiliated with or endorsed by DuckDuckGo.

## Lumo logo

File: `app/src/main/res/drawable/ic_logo_lumo.xml` and the same shape in `app/src/main/assets/settings.html` (`LOGOS.lumo`).

Source: Proton's Lumo cat icon, [ProtonMail/WebClients](https://github.com/ProtonMail/WebClients) commit `9d46a79`,
`packages/styles/assets/img/lumo/lumo-cat-icon.svg` (Lumo's cat with its padlock bell), licensed GPL-3.0 (the licence of
LLM Central too), Copyright (c) Proton AG. Changed for the badge: one colour (ears and head as one outline, eye whites cut
out, pupils kept, the collar left as a gap, the bell 1.5× larger with its keyhole cut out), centred and scaled, path
rewritten without arcs. Lumo is a trademark of Proton AG. LLM Central uses it only to show that an account is Lumo; it
is not affiliated with or endorsed by Proton.

## Provider logos (ChatGPT, Claude, DeepSeek, Z.ai, Gemini, Venice, Brave)

Files: `app/src/main/res/drawable/ic_logo_chatgpt.xml`, `ic_logo_claude.xml`, `ic_logo_deepseek.xml`,
`ic_logo_zai.xml`, `ic_logo_gemini.xml`, `ic_logo_venice.xml`, `ic_logo_brave.xml`, and the same shapes in `app/src/main/assets/settings.html` (`LOGOS`, original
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
