# 青播 1.1.1 离线播放验证

[返回使用说明](../README.md#hentaipark-离线媒体库) · [查看发布附件](https://github.com/FORSTNOVA/NovaPlayer/releases/tag/v1.1.1)

2026 年 12 月 27 日，在一台已 Root 的 Android 17 手机上，用 HentaiPark 0.17.1 的实际离线下载对比青播 1.1.0 和 1.1.1。旧版能从头播放的分片视频，在中途跳转后会停止输出。升级后，从同一位置打开、快退及多次跨分片拖动均能继续播放。

## 复现与修复

| 操作 | 1.1.0 | 1.1.1 |
| --- | --- | --- |
| 点「通过 Root 读取下载」 | 已授权，仍提示找不到默认目录。手选目录可读 | 默认读取和手选目录均可读。两种入口都能把作品加入首页 |
| 从约 08:49 打开分片视频 | 画面和声音停止，Media3 报 `Loading finished before preparation is complete` | 从原位置继续，播放位置、视频帧时间和音轨输出均递增 |
| 从约 00:38 快退 10 秒 | 进程达到 256 MiB 堆上限，出现 `OutOfMemoryError` 并重启 | 回到约 00:28 后继续播放，进程保持不变 |

### 为什么已经授权仍会找不到目录

在测试设备上，`su` 启动的进程继承了应用隔离的挂载视图，无法看到默认应用的数据目录。[RootMedia](../app/src/main/java/com/novaplayer/app/data/RootMedia.kt) 在已授权的子进程中比较当前 Android 用户的目录和系统视图。两者不同时，使用系统的 `nsenter` 切换读取进程的挂载命名空间。文件访问仍经过原有的只读接口和路径检查。

### 为什么从头能播，跳到中间却会卡住

测试视频长 18 分 49 秒，共 226 个 TS 分片。检查各分片开头的 20 个传输包时，每片都能找到 H.264 关键帧，只有第一片同时带有解码所需的 SPS 和 PPS。顺序播放可以沿用先前读到的参数。跳出缓冲区后，新的解析器从中间开始读取，缺少建立视频轨道所需的参数。

1. [AvcPrefix](../app/src/main/java/com/novaplayer/app/playback/AvcPrefix.kt) 跨数据块检查首个视频帧之前是否已有 SPS 和 PPS。等待判断时最多暂存 256 KiB。
2. 需要补充参数时，[ParkPlaylist](../app/src/main/java/com/novaplayer/app/data/ParkPlaylist.kt) 根据已校验的本地清单定位当前连续时间段的首片。`#EXT-X-DISCONTINUITY` 会划分新的时间段。
3. [ParkTsExtractor](../app/src/main/java/com/novaplayer/app/playback/ParkTsExtractor.kt) 用单独的解析器探测首片开头，只向实际解码流程传递 SPS 和 PPS。音频、画面与时间戳仍取自目标分片。首片缺失或无法取得参数会报告错误。

## 真机复测方法

1. 覆盖安装调试版。在「文件夹 → HentaiPark」分别测试默认读取和手选下载根目录。点「查看」，确认普通媒体与离线媒体共用列表，同路径文件只显示一次。
2. 在「媒体库 → 视频」打开离线 HLS，先从头播放，再跳出当前缓冲范围。测试向前、向后、接近片尾、暂停拖动和连续四次快速拖动。暂停时松手应保持暂停，点播放后应从所选位置继续。
3. 每次播放中跳转后，比较两次 Android 媒体会话位置、SurfaceFlinger 视频帧呈现时间和 AudioFlinger 对应音轨的输出帧数。音轨帧数按采样率换算为时长。三项都要继续增加，避免只看到进度条变化就判定成功。

竖屏 8 次、横屏 4 次大跨度跳转均通过。以下是四次连续横屏拖动后，各取约两秒的采样结果。

| 第一次采样 | 第二次采样 | 播放位置增量 | 音轨输出时长 | 视频帧时间增量 |
| --- | --- | ---: | ---: | ---: |
| 17:13.220 | 17:15.112 | 1892 ms | 2040 ms | 2050 ms |
| 02:04.366 | 02:06.317 | 1951 ms | 2040 ms | 1967 ms |
| 18:05.820 | 18:07.814 | 1994 ms | 2080 ms | 2050 ms |
| 09:02.549 | 09:04.535 | 1986 ms | 2040 ms | 2033 ms |

在这 12 次采样中，Dalvik 已分配堆为 29.0–32.6 MiB。该数值只代表采样时刻。复测期间青播未重启，未观察到内存耗尽。另抽测了 MP4、MP3 和 M4A 的播放、前拖与回拖。

**范围限制**　真机覆盖一台设备、两部视频和两条音声。测试时扬声器音量为零，通过音轨计数确认输出，未做主观听感评价。各项数据的采集时间略有差异，不能用于测量精确的音画同步误差。其他设备的 Root 环境、不同编码和不完整的下载需要分别验证。

## 不使用真实下载复测

[设备测试](../app/src/androidTest/java/com/novaplayer/app/data/RootMediaTest.kt) 使用两个自制的 2 秒纯色 TS 分片。第一片带有 SPS 和 PPS，第二片包含关键帧但省略这两项参数。样本位于 [androidTest/assets/park](../app/src/androidTest/assets/park)，只随测试 APK 打包。

在 Android Studio 中启动独立测试模拟器后，从项目根目录运行以下 PowerShell 命令。完整构建方式见[构建与测试](../README.md#构建与测试)。

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.novaplayer.app.data.RootMediaTest"
```

- `prepareAvcFromMiddleOfLocalPlaylist` 直接从清单的 2500 ms 处开始，即进入第二片 500 ms 的位置。把该用例放到 1.1.0 可复现上述解析错误，1.1.1 达到可播放状态且位置为 2500 ms。
- `cannotBorrowParametersAcrossDiscontinuity` 在两片之间加入不连续标记，确认播放器拒绝从上一段借用参数并明确报告 SPS/PPS 错误。
- [AvcPrefixTest](../app/src/test/java/com/novaplayer/app/playback/AvcPrefixTest.kt) 覆盖分块边界、参数不完整、起始码误判以及暂存上限。
