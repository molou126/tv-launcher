# 悦盒桌面（TV Launcher for Huawei EC6108V9）

[![Platform](https://img.shields.io/badge/Android-4.4.2%20%2F%20API%2019-green)]() [![ABI](https://img.shields.io/badge/armeabi--v7a-orange)]() [![Size](https://img.shields.io/badge/APK-~123KB-blue)]() [![Deps](https://img.shields.io/badge/第三方依赖-0-brightgreen)]()

为华为悦盒 EC6108V9（Android 4.4.2 / armeabi-v7a / **1GB RAM**）定制的 TV 桌面 Launcher。
**纯 framework API 实现，零第三方依赖**——没有 AndroidX、没有 support 库、没有图片加载框架，所有功能手写。

## ✨ 亮点：低版本 Android 老机适配

这套代码是"在 2014 年的硬件上做到 2020 年代体验"的实践，沉淀了一整套老机适配经验：

- **API 19 之下无捷径**：禁用一切高版本 API，焦点动效用 `View.animate()` 而非 `Transition`，列表用 `BaseAdapter` + ViewHolder 手工复用
- **1GB 内存的内存纪律**：壁纸下载带 12MB 上限流式读取 + `inSampleSize` 二次采样；Bitmap 用完即 `recycle()`；应用图标单次查询一次加载
- **TV 交互全手写**：遥控器焦点导航、聚焦放大动画、半透明选中态，全部用原生 View 体系实现，无焦点库
- **老设备兼容性坑全踩过**：
  - Android 4.4 系统字体缺 U+2630（☰）字形 → 改用自绘 PNG 图标
  - 华为盒子安装白名单（`installAPP.xml`）/ 系统静默安装服务（`com.android.SilenceInstall.Start`）绕过方案
  - 缺 `FLAG_ACTIVITY_NEW_TASK` 导致第三方应用启动即退的坑
  - 启动第三方应用时包名/类名/图标反查失败（TV 应用常把图标只放在入口 Activity 上）→ **应用坞把包名、中文名、启动类、图标 PNG 一起持久化**，渲染与启动完全不依赖系统实时反查，并对旧格式配置向下兼容
- **开机网络未就绪的优雅降级**：天气与壁纸本地缓存（启动秒显上次内容）+ 失败自动重试（10s/30s 退避）+ 监听 `CONNECTIVITY_CHANGE` 网络一通自动补刷
- **DLNA 投屏接收端纯手写**：SSDP 设备发现 + AVTransport/RenderingControl SOAP 协议栈，不依赖任何投屏 SDK

## 功能

- **Aerial tvOS 风格首页**：全屏网络壁纸 + 超大细体时钟 + 日期天气
- **天气**：wttr.in 数据源，24 个预设城市 + 自定义城市；焦点高亮 + 确认键弹窗选择，避免遥控器误操作
- **应用坞**：底部半透明圆角 dock，最多 5 个自选应用 + 「＋」添加入口；勾选即固化（名称/图标/启动类持久化，应用已卸载时走兜底链）
- **应用坞管理**：排序（上移/下移）、移除、打开，全程中文名显示
- **全部应用**：网格展示，遥控器焦点导航 + 焦点放大
- **本地视频**：扫描 MediaStore，列表播放
- **投屏接收**：内置自研 DLNA MediaRenderer，手机用 BubbleUPnP / VLC 等推送即可播
- **更换壁纸**：内置 8 组免费可商用图源 + 自定义直链
- **功能菜单（三条杠图标）**：影视 / 投屏 / 设置 / 全部应用 / 更换壁纸 / 应用坞管理 / 退出桌面
- **开机自启**：BOOT_COMPLETED 广播接收 + 设置页开关
- **系统信息**：型号 / 系统版本 / 分辨率 / 存储 / IP

## 编译环境

- JDK 8
- Android Gradle Plugin 3.1.4 + Gradle 4.10.3
- compileSdkVersion / minSdkVersion / targetSdkVersion = **19**

```bash
gradle assembleDebug
# 产物 app/build/outputs/apk/debug/app-debug.apk（约 123KB）
```

## 安装到悦盒

方式一：U 盘 / 推送工具安装 `app-debug.apk`，按遥控器「主页」键 → 勾选「悦盒桌面」→「总是」。

方式二（需网络 adb 或 root shell）。盒子 ROM 对安装有白名单限制（`INSTALL_FAILED_USER_RESTRICTED`）：

1. 已 root：将 `/system/etc/installAPP.xml` 加入应用包名后重启；
2. 或调用系统静默安装服务：
   ```
   am startservice -a com.android.SilenceInstall.Start \
     -t application/vnd.android.package-archive \
     -d file:///data/local/tmp/app.apk
   ```

## 适配范围

理论上兼容所有 Android 4.0+（API 14+）的 TV 盒子/电视；在 EC6108V9（4.4.2，Hi3798MV100）上实测完整可用。

## 已知限制

- 天气与壁纸走 HTTP（Android 4.4 的 TLS 栈老旧，HTTPS 易失败）
- Miracast / 屏幕镜像属系统级协议，普通 APK 无法实现接收端；DLNA 推送可用

## 许可

MIT
