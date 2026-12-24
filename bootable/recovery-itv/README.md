# bootable/recovery-itv

ITV 的 recovery 定制**目录占位**，当前状态：**骨架，未编译验证**。

- 通道 D 的 OTA 走 AOSP 原生 `bootable/recovery`（`RecoverySystem.installPackage`），
  ITVOta 客户端只负责验签与把包交给 Recovery（见 `OtaActivity`）。
- 本目录预留给后续 recovery 定制（ITV 进度页 / 按键映射），由 `Android.mk` 递归收集子目录 Makefile；
  目前不含任何 C++ 代码，避免纳入未经验证的实现。
- recovery 的 UI/升级行为、断电 50 次测试需要真机，本仓库未验证。
