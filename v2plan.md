# v2 Plan

Major version upgrade.

## Ideas

### 1. Merge Files + Playlist tabs (redesign)
- Merge the Files and Playlist tabs into a unified experience.
- **Files** becomes the on-device library: the full list of audio on the device.
- **Playlists** are built by picking tracks from that on-device library pool (instead of being a separate tab/source).

### 2. Remove cover / cover-flow area
- Remove the cover art display entirely (move away from the classic "cover flow" style presentation).
- Rationale: the cover takes up a lot of space without adding much function.
- Replace that space with something more functional, e.g. the queue (or another useful panel), so the UI prioritizes utility over just looking good.

## Scope
- This defines the direction for v2; details/design to be fleshed out.

## 状态（2026-12-23）

两条想法都已经在 1.2 系列里落地，当前发布版为 1.2.0rev2：

1. **Files + Playlist 合并** → 已合并为单个「列表」Tab：All music（全部已列出的曲目）、Most played、Recent，以及用户自建列表。
2. **移除封面区** → 播放器页的大封面已换成播放队列（自下而上读，可拖拽排序）；只在传输控制行保留一张小缩略图，封面本身仍可从封面 sheet 里更换。

设计与实现细节见 README.md 的 "What 1.2 changed" 与 "The Lists tab" 两节。
