# 青播 1.1.2 界面与操作设计

青播围绕三个日常任务组织界面。第一次打开能直接选目录，找到文件后能按眼前的顺序播放，回到媒体库后仍能控制当前队列。应用保留 Android 原生返回手势、系统文件选择器、媒体通知与画中画。

## 实际界面

下方 14 张截图来自 Android 16 模拟器，画面中的文件均为自建样本。连接方式、文件夹状态、自动读取和章节列表来自 1.1.2，其余页面沿用 1.1.0 的截图。点图片可查看原图，也可以[下载离线界面预览](https://github.com/FORSTNOVA/NovaPlayer/releases/download/v1.1.2/NovaPlayer-1.1.2-preview.html)。

| 首次打开 | 混合媒体库 | 音频播放器 |
| --- | --- | --- |
| [<img src="images/welcome.png" alt="首次打开时的文件夹授权入口" width="248">](images/welcome.png) | [<img src="images/library.png" alt="带续播卡和列表快捷操作的媒体库" width="248">](images/library.png) | [<img src="images/audio.png" alt="音频封面、时间栏、播放与辅助操作" width="248">](images/audio.png) |

[<img src="images/video.png" alt="横屏视频播放器" width="790">](images/video.png)

[<img src="images/tablet.png" alt="宽屏深色模式下的导航侧栏和多列媒体库" width="790">](images/tablet.png)

| 收起播放器 | 播放队列 | 窄屏与 200% 系统字号 |
| --- | --- | --- |
| [<img src="images/mini.png" alt="导航上方的迷你播放条" width="248">](images/mini.png) | [<img src="images/queue.png" alt="显示当前条目和循环模式的队列" width="248">](images/queue.png) | [<img src="images/large.png" alt="窄屏上的独立倒计时与完整读数" width="248">](images/large.png) |

### HentaiPark 自动读取

首次连接成功后，文件夹页显示合并到媒体库的条目数。作品页显示已保存的来源。要核对顺序，点开作品即可看到分集编号。[查看操作与验证步骤](auto-read.md)

| 选择连接方式 | 重启后的文件夹状态 | 自动读取的来源和作品 |
| --- | --- | --- |
| [<img src="images/sources.png" alt="选择手动根目录或默认下载记录" width="248">](images/sources.png) | [<img src="images/connection.png" alt="文件夹页显示已连接，8 项已加入媒体库" width="248">](images/connection.png) | [<img src="images/auto-read.png" alt="HentaiPark 自动读取默认应用的下载记录" width="248">](images/auto-read.png) |

| 按章节顺序浏览 | 普通文件与离线下载 | 音轨关联字幕 |
| --- | --- | --- |
| [<img src="images/chapters.png" alt="海岸四时列出四个已完成章节" width="248">](images/chapters.png) | [<img src="images/mixed.png" alt="普通条目和 HentaiPark 音轨、HLS 视频在同一列表中" width="248">](images/mixed.png) | [<img src="images/captions.png" alt="播放本地音轨时显示关联的 SRT 字幕" width="248">](images/captions.png) |

## 设计参考与实现

| 参考资料 | 在青播里如何使用 |
| --- | --- |
| [Google Material 3 导航栏](https://developer.android.com/develop/ui/compose/components/navigation-bar) 和 [Apple HIG 标签栏](https://developer.apple.com/design/human-interface-guidelines/tab-bars) | 四个入口的名称、位置和顺序保持一致。添加来源、搜索与排序属于当前页操作。音乐收起后，播放条位于手机底部导航上方。 |
| [Android 自适应布局](https://developer.android.com/develop/ui/compose/build-adaptive-apps) | 根据当前窗口可用宽度排版。达到 600 dp 时启用侧栏，媒体列表以 360 dp 为最小列宽自适应分列。横屏音频页将封面和控制区并排显示。 |
| [Apple HIG 搜索](https://developer.apple.com/design/human-interface-guidelines/searching) | 在当前页搜索，输入框写明搜索范围。切换视频或音乐时保留关键词。清空输入可以继续搜索，退出搜索则回到原来的浏览位置。 |
| [Microsoft Fluent 2 工具栏](https://fluent2.microsoft.design/components/web/react/core/toolbar/usage) | 「播放全部」、数量和排序放在列表上方。媒体库行尾可直接添加到播放列表。列表详情行有多个操作，点「⋮」再选择。移除条目、删除列表、断开来源和清空历史均需确认。 |
| [Apple HIG 视频播放](https://developer.apple.com/design/human-interface-guidelines/playing-video) 和 [Android 画中画](https://developer.android.com/develop/ui/views/picture-in-picture) | 视频中部保留播放、暂停和切换，底部集中进度、倍速、定时、队列和全屏。按视频画面实际边界进入画中画，小窗内收起应用控件。 |
| [Android 控件无障碍](https://developer.android.com/develop/ui/compose/accessibility/api-defaults) | 常用图标按钮使用 48 dp 触控区域，图标提供操作说明，分类与导航标注选中状态。窄屏保留排序方向，放大文字时重新排布时间标签。 |

这些资料用于选择交互方式。青播的色值、图形、尺寸、显示时机与快捷操作由本项目确定。

## 状态与返回行为

| 当前场景 | 操作结果 |
| --- | --- |
| 没有添加来源 | 先展示「选择文件夹」。点「其他来源」可选普通文件夹、Root 目录或 HentaiPark。 |
| 已添加来源 | 优先展示本地索引。手动重新扫描时保留已有列表并显示进度。读取失败时显示原因与重试入口。 |
| 继续播放 | 没有活动队列且未在搜索时，在当前分类里找最近一个有有效进度的文件。点卡片从该文件继续。 |
| 点播与播放全部 | 媒体库和播放列表按当前分类、关键词与排序形成队列。点单行从该项开始，播放全部从首项开始。最近播放只打开所点的一项。 |
| 批量添加 | 按勾选顺序加入列表。旋转屏幕或在选择页搜索不会丢掉已勾选项。返回上一级取消这次添加。 |
| 正在播放 | 打开队列可直接切换条目。收起后点迷你条标题恢复同一会话。点关闭按钮停止并清空当前队列，保留保存过的进度。 |
| 视频全屏 | 返回先退出全屏。再返回时根据「视频后台播放」决定是否保留声音。播放中开启该选项且系统允许时，按 Home 进入画中画。 |
| 视频拖动 | 播放中闲置 3.5 秒后收起控制栏。拖动、暂停、缓冲和操作面板打开时保留控件。普通视频提供预览画面，本地 HLS 只显示时间。松手后提交跳转，暂停时拖动会保持暂停。 |
| 离线下载 | HentaiPark 单独保留作品层级，连接后同时进入媒体库。1.1.2 会记住上次成功的来源，打开时自动读取。失败时可重试、更换或断开。断开后忘记来源并移除队列里的对应条目，保留其他文件的相对顺序。 |
| 历史记录 | 实际开始播放的普通媒体才进入最近播放。HentaiPark 专用条目和外部临时打开的文件排除在外。清空记录不删除原文件和续播进度。 |

## 视觉与阅读

- 媒体库跟随系统浅色或深色模式。浅色使用青绿色 `#006B59` 标出选中项，深色使用薄荷色 `#80E5C3`。当前播放项同时使用图标和文字强调。
- 混排列表采用同宽缩略图，标题左边缘保持一致。纯视频列表使用横向预览。音频优先显示内嵌封面，没有内嵌封面时按文件标识绘制唱片封套。读取失败显示错误图标。
- 播放页固定深色，视频画面上仅在操作时叠加控件。标题支持滚动，媒体库可单独调整列表文字大小。
- 系统输入法显示期间，手机底部导航和播放条让出结果展示空间。关闭输入法后恢复。

## 验证入口

[构建说明和实测范围](../README.md#构建与测试) · [应用界面源码](../app/src/main/java/com/novaplayer/app/ui) · [队列与浏览规则测试](../app/src/androidTest/java/com/novaplayer/app/ui/LibraryInteractionTest.kt) · [时间显示测试](../app/src/test/java/com/novaplayer/app/util/TimeLabelsTest.kt)

手动回归时可先在含视频及音乐的文件夹中搜索，再按当前结果播放并核对队列。随后测试批量勾选时旋转、在迷你播放条切歌、全屏返回、开启定时后调整系统字号，以及在系统画中画中展开同一条视频。

在已 Root 的 Android 17 手机上，1.1.2 验证了[重启与返回前台后的自动连接](auto-read.md#验证范围)。1.1.1 的[离线播放验证记录](hls-verification.md)涵盖两种连接方式、首页混排和横竖屏进度跳转。
