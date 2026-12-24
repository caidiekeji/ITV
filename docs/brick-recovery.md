# 救砖与还原（必读）

> **诚实声明**：本仓库没有真机，以下流程按 PRD 踩坑清单整理，**未逐机型实测**。刷机前请先在对应机型上
> 确认厂商 USB 强刷方式可用（PRD §12.1 #5：每机型救砖路径必须实测）。

## 原则

1. 刷之前先备份当前分区（`itv-flash` 计划里第一步就是 `dd` 备份 + `adb pull`）。
2. 通道 B 只改 `system` 分区；`boot` / `recovery` / `vendor` / `dtb` 保持原厂，随时可刷回备份。
3. 通道 A 外置启动不改内部存储，**拔卡即回原厂**。
4. 分区表、dtb、DRAM 配置必须与板型一致（刷错 dtb 会黑屏无 log）。

## 还原步骤（通道 B）

1. `fastboot flash system stock_system.img`（备份文件），或使用原厂整包/原厂工具整机刷回。
2. 还原记录见每次重打包输出目录的 `restore_stock.json`（原厂镜像 sha256、路径）。

## 各厂商 USB 强刷（救砖）

| 厂商 | 工具 | 进入方式 | 备注 |
|------|------|----------|------|
| Amlogic | USB Burning Tool | 按住复位/短接 + USB 双公头，上电 | 需要原厂整包 img；保留 `usb_burning` 模式 |
| Rockchip | RKDevTool | 按住恢复键上电进 Loader/Maskrom | 需要原厂 `update.img` / loader + parameter |
| Allwinner | PhoenixSuit / PhoenixUSBPro | 按住 FEL 键上电（FEL 模式） | 原厂包需 `image/` + `config` 目录结构；`xfel` 可救砖 |
| HiSilicon | 方案商工具（如 HiTool 等） | 按方案商说明 | BSP 不公开，无法拿到原厂 system 时**只走通道 E，不要刷机** |

## Recovery 侧

- `ITVOta` 对 `kind=system` 的包调用 `RecoverySystem.installPackage`；非系统签名应用会被系统拒绝，
  客户端会如实显示 `E_RECOVERY_DENIED`（需系统签名/刷机解锁，UI 明示）。
- 应用套件（`kind=app`）OTA 只通过能力链安装 APK，不触碰分区。
- “断电 50 次不砖”需要真机 A/B 或 recovery 支撑，**本仓库未验证**。
