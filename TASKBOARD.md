# Audio Cat — 任务板与项目状态

> 最后更新：2026-12-23  
> 当前版本：1.2.0rev2（已发布）  
> 包名：`com.audiocat`（release） / `com.audiocat.debug`（applicationIdSuffix `.debug`）

---

## 项目简介

Audio Cat 是一款轻量级、完全离线的 Android 音频播放器，专为从本地视频文件中提取音频而设计。不解码视频流，只解码音频，节省 CPU/GPU/电量。支持 MP3/FLAC/AAC/OGG 等音频格式和 MP4/MKV/AVI/MOV/WebM 等视频容器（仅提取音频）。

- 3 个底部导航 Tab：正在播放 / 列表 / 设置
- ExoPlayer (Media3 1.11.1) 音频播放
- Room 数据库 (v6) + SharedPreferences
- 播放路径不挂任何平台音效链：1.2.0rev2 起 EQ、混响、低音增强整体移除；保留音高/速度控制

---

## 设备信息

| 设备 | ADB Serial | Android | 状态 | 备注 |
|---|---|---|---|---|
| Redmi Turbo 4 Pro | `a24aa572` | Android 17 / HyperOS | ✅ 已连接 | 主要测试机；1.2.0rev2 的验证与截图设备 |
| Honor 9X | `C7Y6R19828004113` | Android 10 / EMUI | ⚪ 未连接 | 1.2.0 之前的测试机 |

---

## 已完成的修复 ✅

### Bug 1 — 切歌自动播放不一致
**现象**：切换歌曲时有时自动播放，有时不会。  
**根因**：播放列表中有已删除文件的残留行，切到这些轨道时 ExoPlayer 报错后停止；`PlayerConnection.next()/previous()` 的 fallback 路径使用 `seekToNextMediaItem()` 不触发 playWhenReady。  
**修复**：`PlaybackService.onPlayerError` 删除损坏文件行 + skipBrokenItem；`PlayerConnection.next()/previous()` fallback 路径在 seek 后显式调用 `play()`。

### Bug 2 — 设置页所有开关无法点击
**现象**：设置页所有 toggle 都无法通过点击切换。  
**根因**：`item_settings_row.xml` 的 `rowSettings` 设置了 `clickable="false"` 和 `focusable="false"`；且 `addRow()` 只在有 onClick 时才设监听。  
**修复**：移除 clickable/focusable=false；`addRow()` 对 switch 行改为 rowRoot click → switch.toggle()。

### Bug 3 — 随机播放/拖拽/移除时音频短暂中断
**现象**：切换 shuffle、拖拽重排队列、移除队列项时都有可闻的短暂停顿。  
**根因**：`setShuffle()` / `moveInQueue()` / `removeFromQueue()` 都调用 `pushQueueToPlayer()` → `setMediaItems()+prepare()` → 解码器重建 → 音频空隙。  
**修复**：
- `setShuffle()` 改用 `reorderPlayerPaths()` 辅助方法，使用 `moveMediaItem()` 原地重排
- `moveInQueue()` 改用单个 `moveMediaItem(from, to)`
- `removeFromQueue()` 当移除的非播放项时改用 `removeMediaItem(position)`
- 新增 `reorderPlayerPaths()` 辅助方法（最多 n-1 次 moveMediaItem）

### Bug 4 — 封面加载不充分（双重节流 bug）
**根因**：`enrichBacklog()` 先对候选集 `.take(artBudget)`，然后传给 `enrich()` 内部又 `.take(artBudget)`，导致大曲库封面增量加载被严重限制。  
**修复**：移除 enrichBacklog 中的重复 take。

### Bug 5 — Shuffle 状态 UI 不同步
**现象**：开启随机播放后，Shuffle 按钮始终显示关闭。  
**根因**：`PlayerConnection.syncAll()` 和 `refreshQueue()` 都读 `player.shuffleModeEnabled`，但该值始终为 false（app 管理 shuffle 靠重排 item，不设原生 shuffleMode）。  
**修复**：改为从 `service.queue.shuffle` 读取；`onShuffleModeEnabledChanged()` 仅在 service 为 null 时生效；`PlaybackService.queue` 改为 internal。

### Bug 6 — pruneMissing 音量检测错误
**根因**：`volumeOf()` 固定取 segments[1] 和 segments[2]，当 SD 卡路径嵌套 >3 段时返回错误的 mount point。  
**修复**：重写为正确区分内部存储和可移动存储。

### Bug 7 — 冷启动短暂显示"Nothing playing"
**现象**：App 冷启动约 0.5s 内界面显示"没有正在播放"，随后才切回上次播放的歌曲。  
**根因**：MediaController 连接和 service 恢复队列（含数据库查询）是异步的，期间 player timeline 为空，`refreshQueue()` 会把 `currentTrack` 置空，界面就渲染空态。  
**修复**：`PlayerConnection` 启动时同步预填上次会话快照（`QueueRestore.provisional`），空 timeline 时若 `restoringSnapshot` 为真则不清空状态；快照同时保存 title/artist，首帧即显示真实元数据。

### Bug 8 — 冷启动底部导航图标先高后沉（跳动）
**现象**：App 冷启动时 Player/Playlist/Files/Settings 四个底部导航图标先显示在偏高的位置，随后下沉到最终位置。  
**根因**：Material `BottomNavigationView` 的选中态"active indicator"（选中项背板/胶囊）比图标晚一步初始化，其出现时改变 item 内部布局高度，把图标整体下推（实测冷启动首帧 iconTop=0，约 500ms 后变为 13）。  
**修复**：`MainActivity.setUpBottomNav()` 中调用 `binding.bottomNav.isItemActiveIndicatorEnabled = false` 禁用该指示器，消除延迟布局变化。设备验证：冷启动 dump1（启动即抓取）与 dump2（+800ms）nav/icon/label 的 bounds 完全一致，无跳动。权衡：选中项不再显示背板胶囊，仅靠图标与文字颜色区分。

### Bug 9 — 冷启动进度条先归零再跳回上次位置
**现象**：App 冷启动时播放进度条先停在最左端（0），随后才跳到最后播放到的位置。  
**根因**：快照只保存了 `positionMs`，未保存 `durationMs`。首帧预填只有位置没有时长，UI 的 `if (duration > 0)` 守卫判定时长为 0，进度条停在 0；同时位置 ticker 每 500ms 用 `player.currentPosition` 覆盖状态，而恢复窗口内 timeline 为空、currentPosition 读为 0，把预填位置也归零；恢复完成后时长/位置就位，进度条一次性跳到正确位置。  
**修复**：
- `PlaybackStateStore` 快照新增持久化 `durationMs`，`PlaybackService.persistState()` 保存时长
- `PlayerConnection.preseedFromSnapshot()` 同时预填位置与时长，首帧即可把进度条放到正确位置
- 位置 ticker 增加恢复窗口守卫（`restoringSnapshot && mediaItemCount == 0` 时跳过，不覆盖预填位置）
- `onMediaItemTransition` 在恢复窗口内不把位置归零（恢复会以新 playlist 触发该回调）
- 兼容旧快照：缺少 `durationMs` 字段时按 0 处理，行为与旧版一致
**验证**：debug 设备读写 seed 快照（positionMs=42000/durationMs=180000）冷启动，UI dump 首帧即显示 `bigPosition=0:42`、`bigDuration=4:24`，不再是 0:00。

---

## 已实现的新功能 🎯

### 功能 1 — Playlist 泳道拖拽排序
用户可通过 lane card 前端的 6-dot 拖拽手柄重新排列 playlist 顺序。  
**实现**：新增 `ic_drag_handle.xml`；修改 `PlaylistLaneAdapter` 增加 `onStartDrag` 和 `moveLaneItem()`；`PlaylistFragment.setUpLane()` 创建 `ItemTouchHelper.Callback` 处理水平拖拽；"All songs" 卡片固定首位不可拖拽；`Playlist` 实体新增 `lane_order` 列（DB v3→v4）；`PlaylistDao.setLaneOrder()` 持久化新顺序。

### 功能 2 — Playlist 折叠下拉菜单
在 header 区域新增下拉按钮，点击弹出 `ListPopupWindow`，以逐行列表展示所有 playlist（不含歌曲），点击即切换到对应 playlist。  
**实现**：header 新增 `btnPlaylistPicker`；`PlaylistFragment.showPlaylistPicker()` 创建 ListPopupWindow（宽度 60% 或 200dp）；维护 `laneRows` 快照。

### 功能 3 — 冷启动性能优化
播放快照 JSON（约 34KB / 520 条）由 `AudioCatApp.onCreate` 在 IO 线程预热解析一次，`PlayerConnection` 的预填首帧与 `PlaybackService` 的队列恢复都复用这份缓存，首帧主线程不再解析 JSON，launch 时间约 900ms（无可见回归）。

### 功能 4 — 首帧只构建前两页，其余页在首帧后预热
ViewPager2 原本在首帧前就把 4 个 Tab 页全部构建+布局（Files/Settings 最重），约占冷启动 200ms+。现在首帧只构建 Player/Playlist 两页，`doOnPreDraw` 在首帧绘制完成后把 `offscreenPageLimit` 升回 3 预热其余页。实测 Redmi Turbo 4 Pro 冷启动 TotalTime 从 ~880-950ms 降到 ~656-713ms（-25%），首帧后约 270ms 内四页全部就绪，Tab 切换依旧即时。

### 功能 5 — 左右滑动切换 Tab
栅格区域（页面空白处）左右滑动可直接切 Tab，无需点击底部导航。`MainActivity.setUpPager()` 设置 `binding.pager.isUserInputEnabled = true`（此前为 false 禁用了手势）。UI 层级验证：pager `scrollable=true`。注意：页面内可横向滚动的列表（如 Playlist lane）的横滑手势会由内层控件消费。需真机手指验证手感。

---

## 1.2.0 系列：已发布 🎉

### 1.2.0 — 安静起播 + Listed/Unlisted 拆分
- 播放器页面改为「播放队列」（自下而上读），原来占满页面的封面移走。
- Files / Playlist 两个 Tab 合并为一个「列表」Tab；新增批量选择、批量改名、批量删除。
- 「最常播放 / 最近播放」只统计真正播放过的歌曲，并显示播放次数。
- 时长阈值改为 10s / 30s / 60s / 120s 四档，由扫描器执行。
- 播放队列行可拖拽排序，顺序持久化。

### 1.2.0rev1 — 起播爆音（含冷启动）
- **根因**：增益规则没有收拢。`setLevel()` 只要调用方要全增益就给全增益，而 `applySettings()` 在 `onCreate()` 里就要全增益——服务刚建好、还没开始播放时，增益已经是满的，解码器交出来的第一批样本直接全速送到喇叭。
- **修复**：规则收进 `setLevel()` 一处——只要 `player.isPlaying` 为 false，增益就压到 0；播放器创建时 `volume = 0f`。
- **实测**（`dumpsys media.audio_flinger`）：1.2.0 的音轨建在 0 dB，rev1 建在 -inf，然后 `-inf → -40 → -36 → -32 → -30 dB` 渐入约 400ms。

### 1.2.0rev2 — 均衡器才是爆音的真正来源
- **根因**：App 在音频 session 上创建平台 `Equalizer`。Android 全局共享同一份均衡器状态，于是引擎继承了系统自己的曲线——测试机上实测 `[3.0, 0.0, 0.0, 0.0, 3.0]` dB（+3 dB 低频 +3 dB 高频）；插入效果链还会让音频走厂商 DSP，重启后第一首歌以「涨潮」的方式进来。
- **修复**：effects 子系统整体删除（引擎、界面、两个适配器、预设存储、两个设置项，共 1471 行），播放路径恢复为裸音频。
- **实测**：播放时 `dumpsys media.audio_policy` 里没有 `EqualizerBundle`，logcat 无 FATAL EXCEPTION，用户确认爆音消失。
- **顺带**：旧的两个设置键（`effects_enabled`、`active_preset`）在保存时清掉。

### 文档与截图
- README 覆盖全部改动；六张截图在 Redmi 上按 1.2.0rev2 发布版重拍（深色主题、裁掉系统状态栏、歌名与封面打码）。
- `main` 与 `v2` 已合并到同一提交。

---

## 待手动验证（在 Redmi Turbo 4 Pro 上）🔴

- [x] **冷启动恢复**：杀掉进程重启后立即显示上次歌曲，无"Nothing playing"闪屏（Redmi Turbo 4 Pro）
- [x] **冷启动底部导航无跳动**：dump 首帧 vs +800ms bounds 一致（com.audiocat 1.1.6 release 验证）
- [x] **左右滑动切 Tab**：pager scrollable=true（真机手感待手指确认）
- [ ] **开关切换**：所有设置开关正常工作
- [ ] **切歌自动播放**：切歌始终自动播放
- [ ] **封面加载**：扫描后封面正常显示
- [x] **音效/均衡器**：已随 1.2.0rev2 整体移除，播放路径不再插入效果链（`dumpsys media.audio_policy` 中无 `EqualizerBundle`）
- [ ] **蓝牙耳机**：连接/断开自动暂停/恢复
- [ ] **通知栏控制**：播放暂停/下一首/上一首
- [x] **全新安装**：DB 已升到 v6（4→5 加播放次数，5→6 加最后播放时间），显式 migration 保证播放列表与隐藏标记不丢
- [x] **Playlist 拖拽**：1.2.0 起播放队列（队列即播放器页）拖拽排序，顺序可持久化
- [x] **Playlist 下拉菜单**：1.2.0 起合并为一个「列表」Tab：All music / Most played / Recent + 用户自建列表

---

## 文件结构速查

```
app/src/main/java/com/audiocat/
├── AudioCatApp.kt              # 应用入口，DI 容器
├── MainActivity.kt             # 主 Activity，3 个 Tab 的 pager 与底部导航
├── StoragePermissions.kt       # 媒体权限申请
├── data/
│   ├── SettingsStore.kt        # SharedPreferences 封装（含旧音效键清理）
│   └── db/                     # Room 数据库 (v6，显式 migration 4→5→6)
│       ├── Track.kt            # 音轨实体
│       ├── Entities.kt         # Playlist / PlaylistTrack / ScanFolder
│       ├── TrackDao.kt
│       ├── PlaylistDao.kt
│       └── AudioCatDatabase.kt # version = 6
├── playback/
│   ├── PlaybackService.kt      # MediaSessionService：setLevel 静音不变量 + 渐入
│   ├── PlaybackQueue.kt        # QueueEngine：shuffle/repeat/next/previous
│   ├── PlayerConnection.kt     # UI↔Service 桥接
│   ├── PlaybackStateStore.kt   # 播放快照持久化
│   └── PlaybackErrors.kt
├── scanner/
│   ├── LibraryScanner.kt       # 扫描 + 富化队列
│   ├── ScanCoordinator.kt      # 调度扫描任务
│   ├── MediaStoreReader.kt     # MediaStore 查询
│   ├── MediaAccess.kt
│   ├── SongLength.kt
│   ├── ArtworkStore.kt         # 封面缓存
│   ├── CoverFinder.kt          # 同级图片查找
│   └── TrackMetadataReader.kt  # 元数据/内嵌封面提取
├── files/
│   ├── FileOperations.kt       # 重命名/删除 + 媒体库同步
│   ├── RenamePlanner.kt        # 纯函数：改名计划
│   └── FileManagerLauncher.kt
└── ui/
    ├── common/                 # ArtworkLoader / Formatters / ThemeController / Motion / RowDiff / SpeedPicker
    ├── playing/                # 播放器页、队列适配器、封面 sheet、速度选择
    ├── songs/                  # 列表页、单列表详情、筛选 chips、选择栏、批量操作
    ├── files/                  # 库行、批量改名对话框
    └── settings/               # 设置页与文件夹适配器

app/src/main/res/layout/
├── activity_main.xml
├── fragment_now_playing.xml    # 播放器页（队列）
├── fragment_songs.xml          # 列表页
├── fragment_song_detail.xml    # 某个列表里的歌
├── fragment_settings.xml
├── sheet_cover.xml
├── sheet_playlists.xml
├── item_queue.xml
├── item_track.xml
├── item_song_tile.xml
├── item_playlist.xml
├── item_folder.xml
├── item_settings_row.xml
├── dialog_batch_rename.xml
└── dialog_text_input.xml
```

> `effects/` 目录已随 1.2.0rev2 整体删除。

## 常用命令

```bash
# 构建 debug APK
./gradlew assembleDebug

# 安装到已连接设备（Redmi Turbo 4 Pro）
adb -s a24aa572 install -r app/build/outputs/apk/release/app-release.apk

# 查看 logcat
adb -s a24aa572 logcat -d | grep -iE "audiocat|FATAL|AndroidRuntime"

# 启动 app（release 包名 com.audiocat；debug 是 com.audiocat.debug）
adb -s a24aa572 shell am start -n com.audiocat/com.audiocat.MainActivity

# 音频路径体检：还有没有平台效果链
adb -s a24aa572 shell dumpsys media.audio_policy | grep -A1 EqualizerBundle

# 音轨创建/销毁与增益（验证起播渐入）
adb -s a24aa572 shell dumpsys media.audio_flinger | grep -E "AT::add|AT::remove"
```

## 版本管理约定

- 主分支：`main`，与 `origin/main` 同步
- 发布分支：`v2`，1.2 系列（1.2.0 / 1.2.0rev1 / 1.2.0rev2）都在这条线上，`main` 已与之合并
- 版本号标记：commit message 格式为 `Audio Cat X.Y.Z — <简短描述>`
