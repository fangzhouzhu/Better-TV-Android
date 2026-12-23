# Better TV

面向 Android TV、电视盒子和横屏手机的本地播放器。支持 Android 6.0 及以上。使用 Kotlin、原生 Android View 和 Media3 ExoPlayer。应用使用网络和网络状态权限，无账号、日志上报或局域网管理服务。

## 开始使用

首次启动可选择「试播本地演示频道」，两个无声测试片段会循环播放。演示不会覆盖已保存的频道，退出应用后重新启动可恢复原列表。应用没有预置在线电视频道，请使用你有权播放的内容。

| 操作 | 功能 |
| --- | --- |
| 方向上 / 频道加 | 下一个频道，末尾回到第一个 |
| 方向下 / 频道减 | 上一个频道，开头回到最后一个 |
| 确认 / Enter / 点画面 | 打开频道列表 |
| 列表内上下和确认 | 选择并播放，重选当前台可重试 |
| 菜单键 / 列表中按右键再确认 / 点导入按钮 | 打开导入页 |
| 返回 | 收起当前页面或退出播放 |

## 导入

- **订阅地址**会通过 HTTPS 获取一次列表，更新时请重新导入。仅导入快照，不会定期刷新。
- **选择本地文件**使用系统文档选择器。部分电视没有文件选择器，可用另外两种方式。
- **粘贴列表或播放地址**可以直接输入单个 HTTPS 视频地址（例如以 .m3u8 结尾的 HLS 地址）、多行地址、M3U 或 TXT。

确认导入会替换原列表并自动播放第一台。非 HTTPS 链接、空行、无效地址会被过滤，相同地址合并。导入失败或取消时保留原列表。列表和上次选择的频道保存在应用私有空间，清除应用数据可删除。请勿分享带私人令牌的列表。

M3U 格式示例（以下地址均为占位符）：

```m3u
#EXTM3U
#EXTINF:-1,海边
https://example.org/ocean.m3u8
#EXTINF:-1,森林
https://example.org/forest.mpd
```

TXT 格式：

```text
海边,https://example.org/ocean.m3u8
森林,https://example.org/forest.mpd
```

使用 UTF-8，最多 2 MiB、5000 个频道。当前版本不支持明文 HTTP、网页解析、DRM、附加请求头或自动切换备用线路。画面和声音解码能力取决于设备。

## 本地开发

使用 Android Studio 打开本目录。环境为 JDK 17 或 21、Android SDK Platform 35、Build Tools 34.0.0。Gradle Wrapper 已包含在仓库中。通过 Android Studio 选择 SDK，或在本机 local.properties 中设置 sdk.dir，Windows 路径可使用正斜杠。

在 PowerShell 中运行：

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug
.\gradlew.bat :app:installDebug
```

第二条命令需要连接调试设备。调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。

## 真机验收

1. 断网进入演示，验证两个频道都有画面，按上下可循环换台。
2. 打开列表，使用遥控器和触屏分别选择频道。
3. 导入包含两个可访问 HTTPS 频道的列表，验证画面和声音。
4. 切换到第二台，退出并重启，确认恢复第二台。
5. 尝试导入空文件或无效链接，确认原列表仍可播放。
6. 播放中切后台，确认声音停止，返回后恢复播放。
