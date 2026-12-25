# ITV 电视系统功能边界审查与对抗式修复报告

> 审查基线：`main@6fd1ff7`　修复提交：`d8a7efa`、`a44caa5`、`d3ab7c8`、`b9f0c21`（功能收敛、安全修复、真机深链 Bug 修复与桌面收敛）
> 审查范围：PRD 初衷对照、主流电视 OS 功能入口惯例调研、对抗式功能/安全/逻辑/并发审查、修复与 KVM 真机端到端验证。

---

## 1. 核心结论：诊断功能需要吗？

**诊断能力本身需要保留，但不应该作为桌面上的独立应用图标存在。** OTA 升级、系统维护、首启向导同理：

- 电视是「通电即看、遥控器方向键操作」的消费电子产品。用户主屏（Home）应该只放**内容源、观看入口与用户主动安装的电视应用**。
- 诊断/日志导出解决的是**售后排障与研发定位**问题：PRD §15.1 原文设计的使用方式就是 `adb shell itv-diag export /sdcard/`，主战场在电脑端和售后，不是用户桌面。
- 系统升级解决的是**整机生命周期维护**问题：用户偶尔在「设置 → 系统 → 系统更新」里检查一次，平时不该占据主屏黄金货架。
- 真正需要**立即删除**的不是诊断，而是伪装成「自愈」的**假看门狗**（旧 `MaintainerService`/`BootReceiver` 逻辑：累计 3 次开机就触发 Recovery）。正常断电、换台重启、系统 OTA 重启都会累加计数，属于把正常行为误判成故障的破坏性逻辑，已连同开机自启广播整体删除。

### 1.1 功能去留与归位矩阵

| 功能模块 | 预装包是否保留 | 桌面/全部应用独立图标 | 正确入口 | 本次处置 |
|---|---|---|---|---|
| 商店（ITVStore） | 保留（系统包） | **保留**（唯一预装桌面海报） | 桌面「应用」货架 + 全部应用 | 补齐真实已验签应用与静默安装 |
| 设置（ITVSettings） | 保留（系统包） | 不上主屏货架，保留在「快捷功能」与全部应用 | 桌面「快捷功能 → 设置」+ 全部应用 | 收敛分区与跨包配置一致性 |
| 信号源（SourceActivity） | 属于 Launcher 内部页 | 桌面「快捷功能 → 信号源」+ 顶部状态栏 chip | 信号源选择器（非独立包） | 修复黑屏叫不醒/切回黑屏/重连失效等 5 个 bug |
| 系统升级（ITVOta） | 保留 | **移除**（去掉 LAUNCHER/LEANBACK_LAUNCHER） | **设置 → 系统 → 系统更新** | 改为「先校验 → 显式确认 → 安装」两步，防未声明包注入 |
| 系统维护（ITVMaintainer） | 保留 | **移除** | **设置 → 系统 → 系统维护** | 删除假看门狗与开机自启；保留手动环境检查/导出日志/恢复出厂确认 |
| 诊断与日志（ITVDiag） | 保留 | **移除** | **设置 → 开发者 → 诊断与日志导出**；同时支持 PRD 的 adb 调用 | 导出到 `getExternalFilesDir`（adb 可直接 pull），UI 显示完整路径 |
| 首启向导（ITVSetup） | 保留 | **移除**（且运行时不再重复弹） | 出厂首次开机自动进入一次，完成后写入全局标志 | 修复按键 DOWN 整页重建导致焦点按钮点击丢失；保证只跑一次 |
| 手机端计算器/日历/邮件/浏览器等 | 按 FR-13 移除目录 | 不可见 | 不面向电视用户 | `itv_image.py` 真删目录，`AppVisibility` 与模拟器验证双重兜底 |

> FR-08 的「预装 ≤ 8」指**系统级 APK 预装名额**，不是桌面图标名额。旧代码把「预装了 7 个 ITV APK」误解成「必须在桌面上摆 7 个图标」，这是本轮功能跑偏的直接根源。新增的 `itv_lint.py` 门禁规则 `E_INTERNAL_LAUNCHER` 会在 CI 阶段直接拦截任何给内部工具重新加 `LAUNCHER`/`LEANBACK_LAUNCHER` 类别的提交。

---

## 2. 主流电视系统惯例对标

### 2.1 桌面可见性规则（Android TV / Google TV）
Android 官方文档明确规定：电视应用通过在 Activity 上声明 `CATEGORY_LEANBACK_LAUNCHER` intent-filter 被识别为 TV 应用，**用户选择桌面图标时通过该 intent 启动**；官方 TV 应用质量指南 TV-LM 同样要求「安装后应用在 Android TV 启动器中显示启动器图标」。
- 推论：**不想出现在电视桌面的系统组件，就不应声明 LAUNCHER / LEANBACK_LAUNCHER 类别**（保留 `<action android:name="android.intent.action.MAIN"/>` 并设 `exported=true` 供 Settings 显式跳转即可）。这比只靠 Launcher 代码里写黑名单更彻底，因为系统的桌面、语音助手、搜索建议、最近使用列表都走 launcher intent 查询。

来源：`https://developer.android.google.cn/training/tv/get-started/create`、`https://developer.android.google.cn/develop/adaptive-apps/quality-guidelines/tv-app-quality`

### 2.2 系统升级入口
- **Sony BRAVIA（Google TV 机型）**：遥控器快速设置 → `设置 → 系统（或设置偏好设置）→ 关于 → 系统软件更新`。部分 Android TV 机型放在 `帮助 → 状态和诊断 → 系统软件更新`；USB 离线升级也在同一菜单内完成。
  来源：`https://www.sony.com/zh-cn/electronics/support/televisions-projectors-lcd-tvs-android-/xr-65x90l/articles/00028577`、`https://www.sony.com/electronics/support/res/manuals/W001/W0014792M.pdf`
- **Apple TV（tvOS）**：`设置 → 系统 → 软件更新`（含「自动更新」开关与手动「下载并安装」，下载完成后自动重启安装）。
  来源：`https://support.apple.com/zh-cn/108414`、`https://support.apple.com/zh-hans/guide/tv/atvb7e0a4ea5/tvos`

**对标结论**：ITV 没有「关于」单独开桌面页的必要，把 `系统更新` 收进 **设置 → 系统**（分区首行）与主流完全一致；「状态与诊断」作为索尼中间菜单出现，但依然是**帮助/设置层级之下**的行项，绝非桌面图标。

### 2.3 自诊断与工程菜单
- **LG webOS**：官方《TV Self-Diagnosis》给出的入口是 `遥控器 Settings → All Settings（全部设置）→ Support（支持）→ Screen Self-Diagnosis / Sound Self-Diagnosis`，深藏三层子菜单，主屏无图标。
  来源：`https://www.lg.com/ca_en/support/product-support/troubleshoot/help-library/cs-CT52001643-20152250684226OLT/`
- **LG / Samsung 工程服务菜单**：需要专用工程遥控器 `IN START` 键（LG，PIN 常见 0413）或特定按键序列（Samsung `Mute + 1 + 1 + 9 + Enter` 等）才能进入蓝色工厂菜单，普通消费者日常看不到。
  来源：`https://www.zambullo.de/fernseher/lg-tv-servicemenue-entschluesselt-wie-oeffnest-du-das-servicemenue-und-was-findest-du-dort.html`、`https://www.xatakahome.com/televisores/menus-configuracion-secretos-televisores-como-acceder-a-ellos-sirven`

**对标结论**：普通诊断放「设置 → 支持/系统」、高风险工程参数放「开发者/隐藏口令」是行业通行做法。ITV 把 ITVDiag 放进 **设置 → 开发者**，风险隔离合理，同时保留 adb 导出路径满足工程效率。

---

## 3. 对抗式审查发现与修复清单

### 3.1 高危安全 / 系统完整性问题
1. **OTA 未声明载荷注入（包集合不闭合）**
   - 旧逻辑：遍历 zip 中所有 `payload/` 条目逐个安装，但哈希只校验 manifest 里声明的文件。攻击者只需往合法升级 zip 里塞一个额外 APK（无需重新签名 manifest，签名依然通过！），就会被静默安装。
   - 修复：`OtaRules.verifyPayloadSet` + `ZipFile` 遍历，强制要求 zip 内 `payload/` 文件集合与签名 manifest **严格相等**，且逐个比对字节数、校验平铺安全文件名（禁 `../`、绝对路径、子目录、重复名）。主机端 `itv_ota_pack.py verify` 同步加同样校验。
2. **OTA 校验完不经确认直接安装**
   - 旧逻辑：点击本地升级包校验成功后立即进入安装。
   - 修复：`OtaActivity` 重写为两步流程——先显示校验结果（版本、包数、补丁日期），用户**再次显式点击「确认安装升级包 v…」**才执行安装。
3. **OTA `currentRollback()` 基线虚高与 `kind=system` 取错包**
   - 旧逻辑：未写入过回滚计数时默认取自身 APK 的 `versionCode=50000` 作为已用回滚索引，后续任何小于 50000 的合法包都被防回滚规则拒绝；`kind=system` 用 `staged.values().iterator().next()` 取第一个文件可能拿错 APK。
   - 修复：回滚索引基线默认 0，成功安装后把新值持久化到 `Settings.Global`；`kind=system` 明确按 manifest 声明目标/单文件约束处理。
4. **安装结果 `exported` 暴露面与 PendingIntent**
   - 安装结果接收器改为非导出（`exported=false`），`PackageInstaller` 以创建者 UID 回发 `PendingIntent` 可正常送达，外部伪造广播无法触发状态篡改。
5. **特权权限白名单被普通权限污染**
   - 旧 `itv_image.py` 把 manifest 里所有 `<uses-permission>`（含 `INTERNET` 等普通权限）都塞进 `privapp-permissions-itv.xml`。
   - 修复：只写 `PRIVAPP_ALLOWED` 内的真特权权限（如 `INSTALL_PACKAGES`、`WRITE_SECURE_SETTINGS`、`REBOOT`）。同时补齐 `Store`/`Ota` manifest 中原本漏声明的 `INSTALL_PACKAGES`（这是静默安装此前永远无法生效的隐藏根因之一）。
6. **假看门狗误触发 Recovery**
   - 删除 `MaintainerService.java`、`BootReceiver.java` 及 manifest 对应声明与 `RECEIVE_BOOT_COMPLETED` 权限，移除错误计数器自增触发刷机模式的路径。

### 3.2 高严重度逻辑 / 并发 / 可用性 Bug
7. **跨包 SharedPreferences 完全隔离，设置写了别人读不到**
   - 旧逻辑：`ItvRuntime.prefs()` 返回各 APK 自己的私有 SP 文件。结果 Settings 改的**过扫描百分比、屏保超时、遥控按键映射**在其他包里永远是默认值。
   - 修复：新增 `GlobalSettingsPrefs`（实现 `SharedPreferences` 接口，底层映射 `Settings.Global` 键并加 `itv_g_` 前缀），`ItvRuntime.prefs()` 统一改用它；`Itv.applyOverscan` 默认改为 `0%` 并读全局值。
8. **首次进入桌面偷偷把音量降到 20%**
   - 旧逻辑：`HomeActivity.applyFirstBootVolume()` 冷启动后强制压低系统音量。
   - 修复：删除该方法；音量读取/显示/调节/映射均基于真实 `AudioManager`。
9. **商店主线程同步安装导致 ANR + 永远收不到回调**
   - 旧逻辑：在 `ui.post`（主线程）里调安装并等待结果，而 `InstallResultReceiver` 的结果回调也投递在主线程——自锁死等；且 `IPackageInstallObserver` 在 API 28 已不存在，反射必失败。
   - 修复：新建 `PackageInstallEngine` 统一使用公开 `PackageInstaller` Session API（写入分包流、`commit` 携带 `PendingIntent`），后台线程通过 `CountDownLatch`（带超时）等待真实 `STATUS_SUCCESS`；收到 `STATUS_PENDING_USER_ACTION` 时正确启动系统确认 Intent（并区分静默/交互模式决定是否立即结束 latch）。`StoreActivity` 下载→SHA256 校验→大小校验→包名与证书指纹校验→安装**全链路在 IO 线程执行**。
   - 安装前强制校验：下载大小必须等于目录声明 `size`，SHA256 必须一致，包名必须与条目一致，APK 签名证书 SHA256 必须在条目 `signerSha256` 白名单内；下载循环支持最多 5 次重定向（含相对 `Location` 解析）与主机/CDN 白名单，超限流式截断，失败删除残留临时文件。
10. **桌面图标与货架失真**
    - 旧桌面默认推荐行展示「升级/维护/诊断/向导」，商店目录 24 项全部 `verified=false` 导致商店与桌面永远空。
    - 修复：新建 `AppVisibility` 统一桌面货架与全部应用可见性规则（Settings 与 AppRepository 共用）；`store/catalog.json` 上架经过真实证书与 SHA256 核验并重新签名的 NextPlayer（x86_64，用于真机端到端安装）与 Kodi（x86），其余未实测种子项保留 `verified=false` 不上架展示。桌面「应用」行展示 `商店` 与用户新装电视应用。
    - `HomeActivity.onResume` 修复为每次回桌面都重载应用列表：旧逻辑只有「从桌面点图标启动再返回」才刷新，从商店装完应用按 HOME 回桌面看不到新图标。
11. **信源（SourceActivity）5 个连环 Bug**
    - `if (tvView != null && noSignal != null)` 判空导致无信号源对象时黑屏超时后**永远叫不醒**（`noSignal` 字段为 null 跳过 hide）→ 改为无条件隐藏黑屏/无信号层。
    - `onStop` 里 `tvView.reset()`，`onResume` 不重连 → 切后台再回来黑屏 → `onResume` 重连并恢复 `surfaceCallback`。
    - `tune()` 中 `root.removeAllViews()` 清空视图树但未把 `noSignal` 字段置 null → 第二次切换后无信号页再也加不回视图树 → 同步清空字段引用。
    - 按 Back 直接退出信号源 → 改为 Back 弹出/聚焦信号源切换列表，便于用户在 HDMI/AV 间切换。
    - 5 分钟黑屏写死 → 改为读取全局 `KEY_SCREENSAVER` 配置。
12. **首启向导按键 DOWN 整页 `render()` 导致点击丢失**
    - 旧逻辑：第 3 步遥控键学习页 `dispatchKeyEvent` 在 ACTION_DOWN 时整页重建视图树，焦点按钮在 ACTION_UP 之前被 detach，OK 键点击直接丢失 → 改为只更新展示文本 `lastKeyView.setText()`。完成时同时写 `Settings.Global` 的 `itv_setup_done`（`HomeActivity` 两处都会检查）和全局 prefs 键，防止重复进入。
13. **遥控键映射（Keymap / ItvKeys）**
    - 修复 `<key` 标签边界匹配误判、动作白名单校验、`ACTION_NONE`（设为空键后不再执行原功能）与防连发保护；导航键（HOME/BACK/DPAD_CENTER/方向键）保护避免用户把自己锁死在桌面外。跨 ITV Activity 分发统一走 `ItvKeys`。
14. **日志与诊断导出用户根本拿不到文件**
    - 旧 `DiagExporter`/`LogExporter` 写到应用私有内部存储 `filesDir`，adb 非 root 拉不出来，OTA 日志导出只弹 toast 文件名没有真文件。
    - 修复：统一导出到 `getExternalFilesDir(...)`（即 `/sdcard/Android/data/<pkg>/files/...`），adb 无需 root 直接 `adb pull`，UI/toast 展示完整绝对路径。

### 3.3 其他工程与门禁修复
- `itv_lint.py` 原正则写死 `<intent-filter>` 裸标签，给 HOME 加 `android:priority="100"` 后误报 `E_HOME_COUNT` → 修正正则支持属性，并新增 `E_INTERNAL_LAUNCHER` 门禁。
- `itv_store_verify.py` 解析 APK 多 ABI `native-code` 时漏配多值正则 → 已修复。
- 镜像 manifest 记录 `used_bytes_after`（真实 ext4 已用字节），区分 SDK 固定 `system.img` 容器尺寸（2.69GB）与真实内容占用。
- 新增 `default-permissions.xml` 写入 `/system/etc/default-permissions/default-permissions-itv.xml`，让预装的 ITVOta 默认持有 `READ_EXTERNAL_STORAGE` 以读取 `/sdcard/Download/*.zip`（并在 CI 上再用 `pm grant` 兜底）。

---

### 3.4 第一轮 CI KVM 真机对抗取证额外挖出的 4 个深链 Bug（commit `a44caa5` 已修）
第一轮真机 CI（run `51680924400`）未通过（18/34 项），下载镜像实测产物与完整 logcat 后逐帧取证，额外发现以下本地静态门禁永远发现不了的逻辑 Bug：
1. **设备初始化契约颠倒 + 删除模拟器 `SdkSetup` 连带使 HOME 键失效（产品级 Bug）**
   - 取证：镜像构建按 FR-13 删掉了 AOSP 模拟器的 `/system/priv-app/SdkSetup`（`com.android.sdksetup`），而它正是负责写 `device_provisioned=1` 与 `user_setup_complete=1` 的默认初始化器。结果两者恒为 `0`，logcat 明确出现 `WindowManager: Not starting activity because user setup is in progress`，**导致用户按遥控 HOME 键被系统直接吞掉**（商店按 HOME 后前台仍是商店）。
   - 反向门控 Bug：`HomeActivity.maybeLaunchSetup()` 里写了「若 `device_provisioned != 1` 就不启动 ITV 首启向导」。ITV 向导本身就是替代原生 SetupWizard 的初始化组件，若先要求别人标记「设备已初始化」它才肯跑，在真电视 BSP（无模拟器 `SdkSetup`）上向导**永远不会出现**，设备也永远无法完成初始化。
   - 修复：移除 `HomeActivity` 中的 `device_provisioned` 门控，只按 ITV 自身完成标记 `itv_setup_done` 判断；`SetupActivity` 第 5 步「进入桌面」在启动 HOME **之前**同步写入 `Settings.Global.device_provisioned=1` 与 `Settings.Secure.user_setup_complete=1`（`WRITE_SECURE_SETTINGS` 权限已在 priv-app 白名单授予），完整履行 AOSP SetupWizard 契约。CI 验证项同步调整为「向导完成后 `device_provisioned=1`」。
2. **FR-13 按目录名删手机应用漏删 Calculator**
   - 取证：`itv_image.py` 定义了 `FR13_REMOVE_PKGS`（包名集合）但构建函数**从未调用它**，只用了按 `/system/app/<目录名>` 匹配的 `find_fr13_dirs`；基础镜像计算器的目录名不在匹配集合里，实测 `pm list packages -s` 仍存在 `com.android.calculator2`。
   - 修复：`find_fr13_dirs` 改为遍历应用目录内的真实 `.apk` 并用 `aapt2 dump badging` 读取**真实包名**与 `FR13_REMOVE_PKGS` 匹配，仅在无法解析包名时回退目录名匹配，并补 Python 单元测试（覆盖「目录名不含 Calculator 但包名是 calculator2 的目录被删除、非手机应用不误删」）。
3. **`input tap` 在 API 28 电视模拟器上只聚焦不点击（0ms 按压）**
   - 取证：logcat 完整 `injectMotionEvent` 显示 `ACTION_DOWN` 与 `ACTION_UP` 的 `eventTime == downTime`（按压 0ms）。截图证实设置页「系统」磁贴确实获得了焦点高亮（说明坐标是对的、View 收到了触摸），但 `ActivityManager` 从未收到 `SectionActivity`/`OtaActivity` 的启动记录——点击根本没触发 `onClick`，导致后续 OTA、商店安装测试全部级联失败。
   - 修复：验证脚本改用 `input swipe x y x y 160`（160ms 真实按压时长模拟真实手指/触控板点按），并对关键跳转（进系统分区、进 OTA、商店进详情、OTA 对抗/正包校验）增加「目标 UI 文本出现校验 + 最多 3 次条件重试」，失败时额外输出 `*_debug.xml` 完整视图树便于诊断，杜绝盲目点空。
4. **验证脚本自身 `NameError` 使对抗用例退化为普通用例**
   - 取证：脚本重写时用到 `zipfile.ZipFile` 却漏了 `import zipfile`，抛 `NameError` 被捕获后，`evil.zip` 只是 `good.zip` 的原样拷贝（并未追加未声明 APK），使「未声明载荷注入」用例失效。且截图数量不足时 `screenshots_not_blank` 的 detail 仍误打印 `all screenshots have real UI content`。
   - 修复：补 `import zipfile`，确保对抗 zip 真实追加 `payload/undeclared_extra.apk`（不重新签名 manifest）；修正检查项提示文案如实报告截图数量与空白情况。

## 4. 验证策略与对抗测试用例

### 4.1 本地离线门禁（提交前已全过）
- APK 构建：11 个 APK（7 主套件 + 4 LegacyKit）全部编译成功。
- Java 主机单测：47+ 项通过（新增 `StorePolicyTest`、`AppVisibilityTest`、扩充 `OtaRulesTest`），JaCoCo 行覆盖率 91.9%（门槛 ≥70%）。
- Python 工具链单测：79 项全部通过（含 OTA 精确集合/安全文件名单测、privapp 权限白名单过滤、default-permissions.xml 生成、UI XML 文本节点解析/坐标计算等）。
- 三项 CI 门禁：`itv_lint`（errors=0, warnings=0）、`itv_soc_purity`（violations=0）、`itv_sizegate --tier T1`（APK 合计 1.111 MB / 上限 20 MB，全部 PASS）。

### 4.2 CI KVM 模拟器端到端真机验证（`itv_emu_verify.py`）
模拟器验证不再是「`am start` 逐个把内部页面拉起来截图」，而是**模拟真实用户从出厂冷启动一路用遥控器点到底**：

1. 冷启动 `-wipe-data`：自动检测前台进入 `org.itv.setup`（截 `real-08-setup.png`），模拟点击「开始设置/继续/进入桌面」走完向导，断言回到 Launcher、`itv_setup_done=1`；`force-stop` 桌面再按 HOME 断言**不再进向导**。
2. 桌面干净度断言：`pm query-activities` 查询 `LAUNCHER`/`LEANBACK_LAUNCHER` 结果中包含 `org.itv.store`，**不包含** `org.itv.ota`/`org.itv.diag`/`org.itv.maintainer`/`org.itv.setup`；`pm list packages -s` 不含计算器/日历/邮件/浏览器等 FR-13 手机包；默认焦点落在商店海报（截 `real-01-home.png`），按 DPAD_DOWN 焦点落到快捷行（截 `real-02-home-focus.png`）。
3. 真实设置路径：打开 Settings 截 `real-03-settings.png` → 真实 `input tap` 点击「系统」→ 点击「系统更新」→ 断言前台为 `org.itv.ota`。
4. OTA 对抗 + 正包 E2E（CI 上用解出的测试私钥现场打包）：
   - 合法包 `itv_ota_good.zip`（含签名 manifest、rollback_index=3、patch_date 取当前设备安全补丁日期，payload 为同签名 `ITVDiag.apk`）。
   - 对抗包 `itv_ota_evil.zip`：复制合法 zip，**不解签 manifest** 直接追加未声明的 `payload/undeclared_extra.apk`（真实有效 APK）。推入 `/sdcard/Download/`，在 OTA 界面点击对抗包，断言界面出现 `E_PARSE` 且**绝不出现**「确认安装升级包」（证明未声明包在验签后集合比对阶段被拦截，而非走到安装器）。
   - 再点击 `itv_ota_good.zip`，断言出现「确认安装升级包」按钮（截 `real-05-ota.png`），点击确认安装后断言 UI 显示「系统组件更新完成」且 `settings get global itv_g_itv_rollback_index == 3`（证明真实 PackageInstaller 安装成功且跨包全局持久化生效）。
   - 点击「导出升级日志」，从 `/sdcard/Android/data/org.itv.ota/files/ota/itv-ota-log.txt` `adb pull` 回主机断言含 `VERIFY_OK`/`INSTALL_OK`。
5. 商店真实下载安装闭环：进入商店断言显示 `Next Player` 且无「商店暂无可用应用」（截 `real-04-store.png`）→ 点 Next Player 卡片 → 点「安装」→ 后台从 GitHub Releases 下载 25MB APK 并通过 SHA256+签名证书校验静默安装 → 断言 `pm path dev.anilbeesetti.nextplayer` 存在且 UI 详情出现「打开」→ 按 HOME 回桌面断言桌面出现 `Next Player`（截 `real-09-home-with-app.png`）。
6. 诊断与维护真实导出：打开 `ITVDiag` 点「导出诊断包」，从外部目录 pull 回 zip 并用 Python `zipfile.testzip()` 校验完整性且含 `itv_probe.json`、`perf.json`（截 `real-06-diag.png`）；打开维护页点「运行环境检查」「导出运行日志」，pull 校验 zip 有效（截 `real-07-maintainer.png`）。
7. 收尾稳定性断言：所有截图非纯黑/纯色、分辨率 1920×1080、前台 Activity 包名匹配；logcat crash buffer 无 `org.itv` 崩溃，窗口无系统崩溃/ANR 对话框，全程无新增 ITV/unlabeled 相关 SELinux avc denied。

---

## 5. 诚实边界与遗留风险（未硬造实现的部分）

以下项目刻意不做假实现、不做过度承诺，如实列出：

1. **底层基座仍是手机 AOSP 镜像 `sdk_phone_x86_64`（API 28）**：我们在其上裁剪了 Launcher3、手机应用与注入 ITV 系统，但 AOSP `sdk_phone` target 不是 `aosp_tv` target。换真电视 SoC 板子（S905X4/RTD2851A 等）时仍需用对应 BSP 的 TV target 编译 system/vendor（`image_status=requires_vendor_bsp` 标注保持不变）。
2. **`system.img` 容器大小仍为 SDK 原始 2.69GB**：镜像内容减少了，但 ext4 稀疏文件容器尺寸未缩容，已用 `manifest.json` 的 `used_bytes_after` 如实记录真实已用字节数。
3. **过扫描（Overscan）仅对 ITV 自家界面边距生效**：第三方视频 App 全屏播放由其自身 Surface 渲染，`ActivityOverscanProvider` 无法强制改变第三方 Activity 的窗口 inset（除非用 AOSP 系统级 overscan 显示属性或第三方兼容层）。设置页文案已改为如实描述「仅对 ITV 界面生效」，默认 0%。
4. **Wi-Fi 列表连接仍跳转系统 AOSP Wi-Fi 设置页**：在非 Google TV target 且未预授权 `ACCESS_FINE_LOCATION` 时自造 Wi-Fi 扫描列表会踩权限与兼容坑；入口文案已改为如实说明跳系统网络设置。
5. **商店 24 个种子应用里仅上架了 2 个经过真实签名/哈希核验且适配 x86 ABI 的应用**：NextPlayer（用于 CI 下载安装闭环）与 Kodi（用于目录展示）；其余 22 个未实测包保留种子 JSON 但 `verified=false` 不展示，绝不拿假数据凑满货架。
6. **首启向导只保证自动跑一次**：ITVSetup 包仍保留在系统分区以便恢复出厂设置后重新进入；恢复出厂会清掉 `Settings.Global` 中的 `itv_setup_done`，符合「重置后重新走首启」的真实电视逻辑。

---

## 6. CI 真机验证结果（随运行回填）

- **验证提交**：`b9f0c219`（`main`），GitHub Actions run [`51685621816`](https://github.com/caidiekeji/ITV/actions/runs/51685621816)，`completed / success`（2026-12-24T23:22:32Z → 23:30:59Z）。
- **检查结果**：`boot-verify.json` 中 `ok=true`，**36 / 36 项全部 PASS**（首轮 18/34 → 第二轮 34/35 → 最终 36/36），KVM 模拟器启动 32.7 秒，9 张截图全部非空白且前台归属正确，`no_itv_crash=0`、`no_crash_dialogs`、`no_selinux_denials_after_launch=0`。

### 6.1 真机实测通过的关键链路（均为真实操作与真实文件）

| 断言 | 真机证据 |
| --- | --- |
| 镜像内容与 FR-13 裁剪 | 7 个 ITV 包在镜像中、Launcher3 已删；`fr13_phone_apps_removed: present=[]`（按 aapt2 包名删除 Calculator 等手机应用） |
| 首启向导闭环 | 首次开机自动进入 `org.itv.setup/.SetupActivity`（`real-08-setup.png`）；5 步走完后 `itv_setup_done=1`、回桌面；`device_provisioned_after_setup=1`；再次启动 HOME 不重弹向导 |
| 专业电视桌面 | 默认焦点「商店」，按一次 DPAD_DOWN 聚焦「信号源」；`home_shelf_excludes_phone_bloat: []`（Messaging / Search / System Trace / Files 均不在桌面货架）；`real-01-home.png`、`real-02-home-focus.png` |
| 设置 → 系统 → 系统更新 | 真实点击「系统」磁贴进入分区页、点击「系统更新」进入 `org.itv.ota/.OtaActivity`（`real-05-ota.png`） |
| OTA 对抗载荷 | 往合法升级包追加未声明 `payload/undeclared_extra.apk`（不重签 manifest，266 KB）被 `E_PARSE` 拒绝，且不出现「确认安装升级包」 |
| OTA 正包安装 | 校验通过出现「确认安装升级包 v5.0.0-ci-verify」→ 确认后显示「系统组件更新完成」；`itv_g_itv_rollback_index=3` 已持久化 |
| OTA 日志导出 | 「导出升级日志」生成真实文件并 `adb pull` 成功，内容含 `INSTALL_START`/`INSTALL_OK` |
| 商店静默安装 | 目录展示 Next Player（`real-04-store.png`，仅 2 个已核验应用、无重复「精选」行）→ 进详情点「安装」→ `pm path` 得到 `package:/data/app/dev.anilbeesetti.nextplayer-…` 且按钮变「打开」 |
| 装后回桌面刷新 | 按 HOME 回桌面后货架出现 Next Player（`real-09-home-with-app.png`），`has NextPlayer=True` |
| 诊断 / 维护导出 | 诊断导出 `itv_diag_20261224_232923.zip`（`real-06-diag.png`），维护导出 `itv_diag_20261224_233004.zip`（`real-07-maintainer.png`），`adb pull` 后 zip 可解析且含 `itv_probe.json` / `perf.json` |
| 安全与稳定性 | 51 个路径 SELinux label 正确；启动前后 ITV/unlabeled 相关 avc denied 均为 0 |

### 6.2 两轮真机失败暴露并已修复的深链 Bug（本地静态门禁发现不了）

1. 删掉 `SdkSetup` 后 `device_provisioned`/`user_setup_complete` 恒为 0，`WindowManager` 以 `user setup is in progress` 拦截 HOME 键；且 `HomeActivity` 启动向导前反向要求 `device_provisioned=1`，真电视上向导永不出现。→ 向导不再依赖该标志，完成时按 AOSP 契约写入两个标志。
2. FR-13 只按目录名删手机应用，`com.android.calculator2` 残留在基础镜像；`FR13_REMOVE_PKGS` 定义未使用。→ 改按 `aapt2` 真实包名匹配并补单测。
3. API 28 模拟器上 `input tap`（0ms 按压）常只聚焦不触发 `onClick`；验证脚本对关键跳转缺少后置断言与重试。→ 改 160ms 真实按压、关键跳转校验目标 UI 并重试（重试补发遥控器 `DPAD_CENTER`），导出类操作以真实产出文件为后置断言。
4. 验证脚本漏 `import zipfile` 使对抗包退化为普通包拷贝。→ 修复后 `evil.zip` 真正携带未声明载荷并被拒。
5. 桌面货架混入 Messaging / Search / System Trace / Files 等手机或内部工具残留，首卡聚焦放大被左边缘裁切，商店小目录出现「精选」与分类完全重复行。→ 收紧 `AppVisibility`、桌面左侧内边距增至 28dp、目录 ≤4 款时不渲染精选行，并在真机断言里加 `home_shelf_excludes_phone_bloat`。

### 6.3 真机截图（已同步到 `design/preview/real/`）

| 文件 | 画面 |
| --- | --- |
| `real-01-home.png` | 首启完成后的电视桌面：应用行仅「商店」，快捷功能 4 图标，首卡不再裁切 |
| `real-02-home-focus.png` | 按一次 DPAD_DOWN 后聚焦「信号源」 |
| `real-03-settings.png` | 设置 8 磁贴 |
| `real-04-store.png` | 商店 2 个已核验应用，单行分类无重复精选 |
| `real-05-ota.png` | OTA 校验通过并显示「确认安装升级包 v5.0.0-ci-verify」 |
| `real-06-diag.png` | 诊断页导出真实 zip 路径（设置→开发者 进入） |
| `real-07-maintainer.png` | 系统维护页导出真实 zip 路径（设置→系统 进入） |
| `real-08-setup.png` | 首次开机自动运行的首启向导第 1/5 步 |
| `real-09-home-with-app.png` | 商店装完 Next Player 并按 HOME 回桌面后图标已刷新出现 |
