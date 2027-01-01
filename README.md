# 蛋仔帧率破限 · eggy-frame-unlock

蛋仔派对原生高帧率解锁工具：**只改热更脚本**，不改 APK、不改画质与系统设置。支持多档帧率自定义（185 / 165 / 144 / 120 / 90 帧），Shizuku / LSPosed 双通道，一键恢复原版。

> **免责声明**：本项目仅供个人学习、研究与技术交流使用，为非官方工具。使用第三方工具修改游戏文件可能违反游戏用户协议并带来账号风险（包括但不限于限制、封禁、数据异常）；请自行评估并承担全部风险。请勿用于商业用途或二次售卖。如你是游戏版权方并认为本项目存在问题，请联系删除。

## 功能

- 原生高帧率：解除 60 帧限制，帧率下拉可选 **185 / 165 / 144 / 120 / 90 帧**
- 双通道，**Shizuku 优先**：
  - **Shizuku 通道（默认优先）**：已授权 Shizuku 时默认进入 Shizuku 页，载入/恢复优先走 Shizuku（内部 `su` 可用时优先 su，否则 Shizuku）。蛋仔未运行时可直接载入；蛋仔运行时操作前会自动终止蛋仔。
  - **LSPosed 通道（Shizuku 未授权时的回退）**：现代 libxposed-service 读取模块是否生效与作用域；App 通过 Remote Preferences 发送「载入 / 恢复」指令，模块只执行指令，不自动乱改脚本。若蛋仔未运行，界面会提示「请手动打开蛋仔派对。」；打开后模块冷启动在后台执行。
- 载入完成后**不自动打开蛋仔**：两条通道都在回到 App 后播放完成进度，并弹出 10 秒确认框「载入完成，是否启动蛋仔？」；左按钮「暂不启动（N）」倒计时结束自动关闭且不打开蛋仔，点「启动蛋仔」才打开。恢复原版后也不会自动打开蛋仔。
- LSPosed 载入完成后，模块会在结束蛋仔进程前把 App 拉回前台（即使蛋仔是从桌面打开的）。
- 已是目标帧率时不会结束蛋仔、不会改写脚本。
- 农场不掉回 60 帧：屏蔽农场独立的帧率覆盖
- 一键恢复原版：保留两份原版备份与账本；热更更新后能识别原版/补丁/未知状态
- 未知脚本拒改：账本与备份对不上、第三方补丁、文件损坏时不会硬改，给出修复提示
- 首次启动须阅读风险提示并输入确认语；卡片式浅蓝界面、帧率下拉弹性动画、Tab 左右交叉切换、进度条流光
- 更新日志弹窗：检测到新版本或更新后首次打开时显示更新日志；默认收起 3 行，点「展开更新日志」后可上下滑动查看完整内容，再点「收起更新日志」收起；更新后首次打开每个版本只展示一次（全新安装不弹）
- 确认弹窗为彩色状态胶囊（逐条错峰弹入），一眼可辨：
  - 蛋仔派对 **正在运行** / **未运行**
  - 本次 **会修改** / **不会修改或新建** 备份文件
  - 账本与原版备份 **一致** / **对不上** / **待校验** / **待建立**
  - **当前由 Shizuku / LSPosed 进行载入（恢复）**
  - Shizuku 且蛋仔运行中会提示「操作前会自动终止蛋仔派对。」；LSPosed 且蛋仔未运行会提示「请手动打开蛋仔派对。」

## 使用方法

1. 下载安装 `EggFrameUnlock-v1.9.apk`（Android 8.0+，游戏需已安装并至少启动过一次，让 `Documents/script.npk` 存在）
2. **首次打开**：阅读免责声明与风险提示，在输入框完整输入确认语 `我已知风险并阅读声明`，按钮才会启用
3. **Shizuku 模式（优先）**：
   - 先启动 Shizuku 并授权本应用。Android 17 上官方 Shizuku 13.6.0 读不出授权应用列表，请使用支持 Android 17 的版本（如 thedjchi/Shizuku `v13.7.0-thedjchi` 或 thejaustin/ShizukuPlus）
   - 回到 App，Shizuku 页显示「已授权」即代表可用；选好帧率点「载入 N 帧」，确认弹窗会显示「当前由 Shizuku 进行载入」
   - 载入完成后回到 App，弹「载入完成，是否启动蛋仔？」：点「启动蛋仔」打开蛋仔；点「暂不启动」或等倒计时结束都不打开
   - 「恢复原版」同理：只恢复脚本，不自动打开蛋仔
4. **LSPosed 模式（Shizuku 未授权时回退）**：
   - 在 LSPosed 管理器启用「蛋仔帧率破限」，作用域勾选「蛋仔派对」（`com.netease.party`）
   - 回到 App，选好帧率点「载入 N 帧」；确认弹窗会显示「当前由 LSPosed 进行载入」
   - 蛋仔未运行时按提示**手动打开蛋仔派对**（模块需要蛋仔进程启动才会执行；冷启动会把补丁放到后台线程，不卡启动）；蛋仔运行中则会先由模块在后台打补丁，完成后自动结束蛋仔
   - 补丁完成后会自动回到 App，进度条走满并弹 10 秒「是否启动蛋仔」确认框；点「启动蛋仔」才打开
   - 游戏热更覆盖脚本后，在 App 再次点「载入 N 帧」即可（原版备份自动保留两份）
5. **恢复原版**：点「恢复原版」，先把原版备份写回 `script.npk` 并清理补丁缓存；恢复完成后不会自动打开蛋仔。如弹窗提示无法恢复（备份丢失/损坏），请按界面提示修复游戏客户端（重新下载资源）

## 文件与备份

游戏热更脚本：`/sdcard/Android/data/com.netease.party/files/NeoX/Documents/script.npk`

| 文件名（Documents 下） | 说明 |
|---|---|
| `.eggy_frame_unlock_orig` | 当前基线原版（账本 `baseSha` 对应），恢复用 |
| `.eggy_frame_unlock_prev` | 上一代原版（轮换保留第二份备份） |
| `.eggy_frame_unlock_state.json` | 账本 `{baseSha, patchedSha, fps, baseSize, patchSize, auxFp, updatedAt}` |
| `.eggy_frame_unlock_cache` | 兼容旧字段/排障用（判断以账本为准） |
| `.eggy_frame_unlock.lock` | 修补/恢复互斥锁 |

旧版文件名（`.eggy165_orig` / `.eggy165_prev` / `.eggy165_state.json` / `.eggy165_cache`）会在首次运行时自动迁移为新名字，旧备份继续有效。

遇到未知变化时界面会显示「脚本出现未知变化」/「账本与备份不一致」等提示，此时请修复游戏客户端重新下载资源，不要强制写入；若已有有效原版备份，也可用「恢复原版」。

## 工作原理（简要）

- NeoX NPK（mode3 索引）解包 → 解出 NeoX 修改版 Python 2.7 字节码（Rotor + zlib + 反转/XOR）
- `PatchPipeline` 对 `RenderManager` / `GameSettingHelper` / `util_farm` 做最小字节码补丁：
  - 放开非 PC 的 120 帧档，`get_phone_high_fps_limit` 常量改为所选 `<N>` 帧（保留函数开头的 `_high_fps_120` 条件分支，保证「高」仍是设备默认 60、「节能」30）
  - 农场独立限帧函数改为空操作，跟随全局帧率
  - 界面顶部帧率选项文案改为 `<N>帧`
- 补丁长度与原 NPK 条目一致，只回写数据段，索引不变
- LSPosed 模块入口 `com.yg.eggy165.xposed.HookEntry` 使用现代 libxposed API；App 前端用 `XposedService.getScope()` / `getRemotePreferences("eggy165")` 与模块通信；模块状态与指令结果通过显式广播回传 App
- Shizuku 通道通过 `PrivShell`（su 优先 / Shizuku 兜底）在 App 外执行 shell，先校验账本与备份，再打补丁或恢复

## 目录结构

```
src/                  APK 源码（MainActivity / backend / xposed / 补丁核心）
src/com/whale/eggy120/    NPK/字节码补丁核心（基于 FIyingcar/eggy120 扩展）
libs/                 Shizuku 13.1.5、libxposed api/interface/service 102 等依赖
scripts/build.ps1     Windows 构建脚本（JDK21 + build-tools 30.0.3）
tools/                GuardTest（PatchGuard 状态机回归测试）、PipelineTest
docs/demo/            浏览器交互原型（index.html）
docs/UI设计讨论.md    界面设计与迭代记录
dist/EggFrameUnlock-v1.9.apk  构建产物（Release 附件）
```

## 构建

环境：Windows、JDK 21（`D:\AndroidToolchain\jdk21\jdk-21.0.13+9` 可按本机调整）、Android SDK build-tools 30.0.3、platform android-33。`scripts/build.ps1` 里路径默认按本机工具链写死，其他机器需修改。

```powershell
pwsh scripts\build.ps1
# 输出：dist\EggFrameUnlock-v1.9.apk
```

签名使用本机 debug keystore（不入库）。LSPosed 现代模块元数据会写入 APK 的 `META-INF/xposed/{module.prop,java_init.list,scope.list}`。

## 更新

版本更新见 [GitHub Releases](https://github.com/hdusgns/eggy-frame-unlock/releases)。

### v1.9 更新日志

- **更新日志弹窗可收起/展开**：检测到新版本时，更新日志默认收起为 3 行；点「展开更新日志」后以固定高度显示，可上下滑动查看完整内容，再点「收起更新日志」收起。
- **更新后首次打开自动显示更新日志**：更新到新版本后第一次打开 App，会自动弹出当前版本的更新日志（内置文本，离线也能看），每个版本只展示一次，全新安装不弹。
- 内置更新日志为 v1.9/v1.8 全部更新内容。

### v1.8 更新日志

- **Shizuku 优先**：两个权限都可用时默认进入 Shizuku 页，载入/恢复也优先走 Shizuku；Shizuku 不可用时才回退 LSPosed。
- **载入完成后不再自动打开蛋仔**：两条通道都回到 App 显示完成进度，并弹出 10 秒「载入完成，是否启动蛋仔？」确认框；点「启动蛋仔」才打开，「暂不启动」或超时都静默关闭、不打开蛋仔。恢复原版后也不自动打开蛋仔。
- **倒计时放在「暂不启动（N）」按钮上**：倒计时结束的结果是不启动；「启动蛋仔」按钮为固定文字。
- **确认弹窗重做**：彩色状态胶囊（正在运行/未运行、一致/对不上、会修改/不会修改或新建）逐条错峰动画；新增「当前由 Shizuku / LSPosed 进行载入（恢复）」通道说明；提示按通道区分：Shizuku 运行中「操作前会自动终止蛋仔派对。」、LSPosed 未运行「请手动打开蛋仔派对。」
- **LSPosed 载入完成后自动回到 App**：模块在结束蛋仔进程前把 App 拉回前台，从桌面打开蛋仔也能看到完成进度与启动确认框。
- 修复已是目标帧率时 Shizuku 载入仍会先结束蛋仔的问题（无改动不再结束蛋仔）。
- 适配 Android 17 环境：官方 Shizuku 13.6.0 的授权列表异常，可按 README 使用支持 Android 17 的 Shizuku 分支。

## 致谢

- [FIyingcar/eggy120](https://github.com/FIyingcar/eggy120)：NeoX 字节码补丁基础思路
- [ExMC-Github/EggyPartyNeoXResearch](https://github.com/ExMC-Github/New-EggyPartyNeoXResearch)：NeoX Python 字节码 / opcode 研究
- [libxposed](https://github.com/libxposed) 与 [Shizuku](https://github.com/RikkaApps/Shizuku-API)
