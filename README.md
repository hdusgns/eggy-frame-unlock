# 蛋仔帧率破限 · eggy-frame-unlock

蛋仔派对原生高帧率解锁工具：**只改热更脚本**，不改 APK、不改画质与系统设置。支持多档帧率自定义（185 / 165 / 144 / 120 / 90 帧），LSPosed / Shizuku 双通道，一键恢复原版。

- 作者：hdusgns
- GitHub 仓库：https://github.com/hdusgns/eggy-frame-unlock
- 最新版本 / 下载：https://github.com/hdusgns/eggy-frame-unlock/releases/latest
- 当前版本：**v1.6**

> **免责声明**：本项目仅供个人学习、研究与技术交流使用，为非官方工具。使用第三方工具修改游戏文件可能违反游戏用户协议并带来账号风险（包括但不限于限制、封禁、数据异常）；请自行评估并承担全部风险。请勿用于商业用途或二次售卖。如你是游戏版权方并认为本项目存在问题，请联系删除。

## 功能

- 原生高帧率：解除 60 帧限制，帧率下拉可选 **185 / 165 / 144 / 120 / 90 帧**
- 双通道：
  - **LSPosed 模式（推荐，需 root）**：现代 libxposed-service 读取模块是否生效与作用域；App 通过 Remote Preferences 发送「载入 / 恢复」指令，模块只执行指令，不自动乱改脚本
  - **Shizuku 模式（免 root）**：用 shell 身份脚本流程（su 优先 / Shizuku 兜底），界面直接显示状态和进度
- 农场不掉回 60 帧：屏蔽农场独立的帧率覆盖
- 一键恢复原版：保留两份原版备份与账本；热更更新后能识别原版/补丁/未知状态
- 未知脚本拒改：账本与备份对不上、第三方补丁、文件损坏时不会硬改，给出修复提示
- 首次启动须阅读风险提示并输入确认语；卡片式浅蓝界面、帧率下拉弹性动画、Tab 左右交叉切换、进度条流光

## 使用方法

1. 下载安装 `EggFrameUnlock-v1.6.apk`（Android 8.0+，游戏需已安装并至少启动过一次，让 `Documents/script.npk` 存在）
2. **首次打开**：阅读免责声明与风险提示，在输入框完整输入确认语 `我已明确风险并同意声明`，按钮才会启用
3. **LSPosed 模式**（root，推荐）：
   - 在 LSPosed 管理器启用「蛋仔帧率破限」，作用域勾选「蛋仔派对」（`com.netease.party`）
   - 回到 App，LSPosed 页会显示是否已生效；在帧率下拉里选好目标帧率，点「载入 N 帧」（会二次确认）
   - 模块收到指令后写入补丁并结束蛋仔进程，之后手动打开蛋仔；设置 → 界面 → 帧率 选择顶部的「N 帧」
   - 游戏热更覆盖脚本后，在 App 再次点「载入 N 帧」即可（原版备份自动保留两份）
4. **Shizuku 模式**（免 root）：
   - 先启动 Shizuku（或 Sui）并授权本应用
   - Shizuku 页授权后回到帧率卡，选好帧率点「载入 N 帧」；流程会自动停止蛋仔、备份、打补丁、写回并重启游戏
   - 首次可能需要用电脑 ADB 给 `Documents` 目录授予写权限（本机实测 shell 属于 `ext_data_rw` 组可写）
5. **恢复原版**：点「恢复原版」，先把原版备份写回 `script.npk` 并清理补丁缓存；如弹窗提示无法恢复（备份丢失/损坏），请按界面提示修复游戏客户端（重新下载资源）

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
- LSPosed 模块入口 `com.yg.eggy165.xposed.HookEntry` 使用现代 libxposed API；App 前端用 `XposedService.getScope()` / `getRemotePreferences("eggy165")` 与模块通信

## 目录结构

```
src/                  APK 源码（MainActivity / backend / xposed / 补丁核心）
src/com/whale/eggy120/    NPK/字节码补丁核心（基于 FIyingcar/eggy120 扩展）
libs/                 Shizuku 13.1.5、libxposed api/interface/service 102 等依赖
scripts/build.ps1     Windows 构建脚本（JDK21 + build-tools 30.0.3）
tools/                GuardTest（PatchGuard 状态机回归测试）、PipelineTest
docs/demo/            浏览器交互原型（index.html）
docs/UI设计讨论.md    界面设计与迭代记录
dist/EggFrameUnlock-v1.6.apk  构建产物（Release 附件）
```

## 构建

环境：Windows、JDK 21（`D:\AndroidToolchain\jdk21\jdk-21.0.13+9` 可按本机调整）、Android SDK build-tools 30.0.3、platform android-33。`scripts/build.ps1` 里路径默认按本机工具链写死，其他机器需修改。

```powershell
pwsh scripts\build.ps1
# 输出：dist\EggFrameUnlock-v1.6.apk
```

签名使用本机 debug keystore（不入库）。LSPosed 现代模块元数据会写入 APK 的 `META-INF/xposed/{module.prop,java_init.list,scope.list}`。

## 致谢

- [FIyingcar/eggy120](https://github.com/FIyingcar/eggy120)：NeoX 字节码补丁基础思路
- [ExMC-Github/EggyPartyNeoXResearch](https://github.com/ExMC-Github/New-EggyPartyNeoXResearch)：NeoX Python 字节码 / opcode 研究
- [libxposed](https://github.com/libxposed) 与 [Shizuku](https://github.com/RikkaApps/Shizuku-API)

## 更新

版本更新见 [GitHub Releases](https://github.com/hdusgns/eggy-frame-unlock/releases)。
