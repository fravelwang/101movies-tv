# 101Movies TV 壳

把 [101movies.pages.dev](https://101movies.pages.dev) 封装成 Android TV 应用。全屏 WebView 加载线上站点，遥控器方向键/确认键交给页面自己的空间导航，返回键先退网页历史、退不动再退出。

## 为什么加载线上地址

站点是 Vite + Cloudflare Pages Functions：`/api/tmdb`、`/api/tvbox`、`/api/vod`、`/api/sync` 都在 Pages Functions 上，静态打包 `dist/` 会把接口一起打断。壳只负责窗口，解析和播放仍由站点后端完成。

## 构建

```bash
./build.sh
```

需要 `~/android-sdk`（build-tools 35、platform android-35）和 JDK 17。脚本会清空 `build/`、重编资源与 dex、用 `keystore.jks` 签名，产物在 `dist/101Movies-1.0.2-tv.apk`。

首次构建会生成 `keystore.jks`（口令 `101movies`）；以后升级必须用同一个 keystore，否则装不上去。

## 安装

```bash
adb -s <盒子地址>:5555 install -r dist/101Movies-1.0.2-tv.apk
```

## 行为

- 横屏、全屏、常亮，隐藏系统栏；
- 方向键/确认键直接交给页面（站点已做 D-pad 空间导航）；
- 返回键：能后退先 `goBack()`，否则退出；全屏视频时先退出全屏；
- 播放页：`←/→` 快退/快进 10 秒，`确定` 播放/暂停，动作在顶部提示条回显；只在「大画面在播、没有弹层、焦点不在按钮上」时接管，选集弹层里方向键照常移动、确定键选集；
- 选集弹层：壳在捕获阶段处理方向键/确定键，避免站点的空间导航把焦点甩到底部栏；
- 主框架加载失败显示「网络连接失败，按确定重试」；
- JavaScript、DOM 存储、免手势自动播放、MSE（hls.js）都打开。

## 已知边界

- 站点换域名或大改版，需要改 `MainActivity.START_URL` 重新打包；
- 加密片源能不能播取决于盒子的 Widevine；普通 HLS/MP4 在本机（TOX3，Android 11）实测可播；
- `docs/screenshot-*.png` 是 2026-11-29 在 TOX3 上的实机截图：首页、详情、播放中（SONY 片头）。

站点源码：<https://github.com/dexterchock/101movies>（MIT）。
