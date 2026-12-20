# Agent Browser

Android-এ Chrome-ধাঁচের নিজস্ব browser, ভিতরে AI agent নিজে browsing করে —
site খোলা, পড়া, click, type, scroll, tab, download, voice-এ কাজ।

## কোন route বেছে নেওয়া হলো, কেন

তিনটা route যাচাই করা হয়েছে:

1. **Chromium fork** — আসল engine, কিন্তু অফিসিয়াল নির্দেশে 100GB free
   disk, 16GB+ RAM সুপারিশ, git cache একাই ~30GB; বাস্তব full build
   ~30 ঘণ্টা, অথচ GitHub Actions free job সীমা 6 ঘণ্টা ও disk গ্যারান্টি
   14GB। APK 150–310MB। Chrome stable 2 সপ্তাহ অন্তর — প্রতি security
   update-এ rebase+বিশাল build free route-এ টেকসই নয়। আর fork করলেই
   Chrome হয় না: Google Sync (2021 থেকে third-party build-এ বন্ধ),
   Widevine, licensed codec, Safe Browsing API key — পাওয়া যায় না।
2. **GeckoView** — আসল Firefox engine, Maven AAR থেকে build সহজ, মাসে
   version bump সম্ভব; কিন্তু এক architecture-এই APK ~130–150MB,
   A07 (4GB/64GB) ও M10-এর জন্য ভারী, আর page নিয়ন্ত্রণে
   evaluateJavascript নেই — WebExtension plumbing লাগে।
3. **Android WebView + agent loop (বেছে নেওয়া)** — ফোনে আগে থেকেই থাকা
   Chromium-ভিত্তিক WebView engine ব্যবহার করে, তাই APK ছোট, build CI-তে
   free, security update WebView-এর সঙ্গে আসে। AI অংশটা engine নয়,
   agent loop: DOM element তালিকা (ঠিক মাঝখানের coordinate সহ) +
   screenshot vision, click/type/scroll, যাচাই, loop হলে থামা।

সীমা plain ভাষায়: Google OAuth embedded WebView-তে
`disallowed_useragent` দিয়ে blocked, Facebook Login-ও embedded browser-এ
unsupported — তাই login ধাপের জন্য menu-তে "এই page Chrome-এ খুলুন"
handoff আছে। Bot-check/CAPTCHA এলে agent থেমে browser আপনার হাতে দেবে —
bypass-এর মিথ্যা আশা নেই। FLAG_SECURE/biometric screen পড়া যায় না।
Background mic Android-এর অনুমতির সীমায় চলবে।

## Browser

Tabs (popup/login window নতুন tab-এ), address/search bar, back/forward/reload,
history, bookmark, desktop mode toggle, third-party cookie option (default
off), download manager (APK/exe-তে সতর্কতা), file upload, find in page,
zoom, login session থেকে যায়, session restore। আসল Chrome-এর সবচেয়ে
কাছাকাছি: একই Chromium engine (system WebView), "; wv" embedded marker
ছাড়া user-agent, fullscreen video, site camera/mic/location অনুমতি dialog,
JS alert/confirm/prompt dialog, SSL সতর্কতায় নিজের সিদ্ধান্ত, long-press
link menu (নতুন tab/copy), engine crash-এ tab recovery, Safe Browsing।

## AI agent

- বাংলা voice (bn-BD recognizer) + Gemini Live (`gemini-4-live`, স্থায়ী
  default) — Live-এ বললেই browsing কাজ শুরু, barge-in, reconnect।
- যেকোনো site-এ ঢুকতে পারে; শুধু payment/irreversible কাজে
  (pay/buy/order/send/delete/bKash/Nagad/bank) approval card।
- OTP/password নিজে type করে না; password field দেখলে agent থামে,
  screenshot-ও পাঠায় না। Password-এর লেখা কোনো provider/training-এ যায় না।
- Free model lane: Gemini 3.5 Flash-Lite / 3.8 Flash / 4 Hydrogen /
  3.6 Flash / 3.1 Flash-Lite, Groq Qwen3.8, OpenRouter Gemma4:free +
  Nemotron VL:free, SambaNova Gemma4, NVIDIA Nemotron VL, Z.ai GLM-4.6V
  Flash। API failover + model failover + key rotation (cooldown সহ),
  bulk API key upload (prefix auto-detect), সব API/model test।
  Key Android Keystore দিয়ে encrypted; APK/log-এ কোনো key নেই।
  Key শুধু নিজের provider-এর HTTPS origin-এ যায়।
- Training mode: button/voice-এ scan — element-এর নাম+জায়গা app-এ save,
  পরে কাজে reuse; JSON export করে GitHub-এ রাখা যায়। Password/OTP/private
  লেখা/screenshot save হয় না।
- দীর্ঘ কাজ: foreground service + notification STOP, wake lock,
  battery optimization বন্ধের নির্দেশ, lane fail হলে reconnect/failover।
- **Background voice:** Live শুরু করলে microphone-type foreground service
  চালু হয় (notification দেখা যায়), তাই অন্য app-এ গেলেও voice command
  শোনা ও কাজ করা যায়; page JS-ও background-এ চলতে থাকে। Android-এর
  নিয়মে Live প্রথমে app খোলা অবস্থায় শুরু করতে হয়, mic অনুমতি লাগে,
  আর Samsung battery optimization Unrestricted না করলে দীর্ঘ সময়ে
  system বন্ধ করে দিতে পারে।
- Skydive-ধাঁচের mouse pointer: agent click/type করার আগে নীল তীর
  element-এর মাঝখানে glide করে যায়, ring+label দেখায়, click-এ ripple।
- STOP bubble default লুকানো (toggle আছে); notification/app/voice
  "থামো" দিয়ে সবসময় STOP।

Screenshot/DOM বেছে নেওয়া provider-এ যায়; Gemini free tier-এ Google
content review করতে পারে। Password/OTP/banking screen-এ চালাবেন না।

## Build

GitHub Actions: unit test → release APK → auto release (v1.0.<run>).
CI fail হলে job summary-তে exact failing error line আসে।
Green CI মানেই ফোনে প্রমাণ নয় — phone batch test বাকি থাকে।
Debug-signed APK; pinned signing বসালে upgrade-in-place হবে।
