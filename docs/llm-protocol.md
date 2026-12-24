# LLM 开发协议与数据契约

## 开发约束（PRD §12.6 / §13）

- 禁止让 LLM 生成内核驱动/驱动补丁；驱动只能来自 BSP。
- AOSP 改动以 `patches/<aosp-ver>/` 补丁交付；本仓库不直接改 AOSP 源码，能用 overlay/product 变量的不用 patch。
- 每张任务卡只做一件事（≤500 行），一卡 = 一文件或一模块。
- 禁止新增第三方依赖；业务代码禁止写 SoC 判断；SoC 参数必须标“以实测为准”。
- shell 脚本必须 `set -euo pipefail`。
- 每个 PR 必须给出：① 变更文件 ② 需求编号 + 3 行说明 ③ 验证命令与预期现象 ④ 预算影响（体积/包数/服务数）⑤ 回滚方式。

## 数据契约

### 1. Probe（`itv_probe.py` 输出 = 设备端 `Probe.fromJson` 输入）

```json
{
  "soc": {"vendor": "Amlogic", "model": "Unknown", "kernel": "unknown", "hardware": "amlogic", "board": "sc2"},
  "android": "11", "api": 30, "ram_mb": 2048,
  "decoder": {"h264": true, "hevc": true, "av1": false, "max_4k60": false},
  "audio": {"hdmi_passthrough": ["ac3"], "pcm_channels": 2},
  "display": {"modes": ["1080p60"], "hdr": []},
  "input": {"tif": false, "cec": false, "hdmi_ports": 0},
  "features": {"wifi": false, "bluetooth": false, "ethernet": false},
  "storage": {"sd_boot": false, "usb_boot": false, "emmc": true},
  "secboot": {"avb": false, "verity_disablable": false, "verity_mode": ""},
  "perf": {"tier": 2, "tier_override": 0},
  "probe_source": "dump:/path"
}
```

未知设备输出 `soc.vendor="Unknown"`，所有能力为空/false，不崩溃。`--fact key=value` 可覆盖任意字段（如 `storage.sd_boot=true`）；
非法值（如 `api=abc`）被忽略。厂商识别顺序：build.prop 硬件字段前缀匹配 `itv_fallback_hooks.json` 的 `match.hardware`。

### 2. Route（`itv_route.py --probe p.json [--check '{"has_bsp": false}']`）

```json
{"vendor":"Amlogic","api":30,"tier":2,"available_lanes":["A","B","D","E"],
 "recommended_safety":"A","recommended_fidelity":"D","repack_recommended":true,"unknown_soc":false,
 "lanes":{"A":{"lane":"A","name":"外置启动 SD/USB","available":true,"reason":"...","fidelity":95}, "...": {}}}
```

### 3. Capability 调用契约（`AdapterRegistry.invoke`）

`Result{status: OK|UNSUPPORTED|ERROR, provider, message, data}`；Provider 永不抛到上层（registry 捕获并记录）。
`Capability` 枚举 15 项：`display.mode, display.hdr, audio.passthrough, input.source, input.cec, pkg.silent_install,
display.overscan, display.screensaver, net.bluetooth, net.wifi, net.ethernet, storage.usb, decoder.av1, secboot.avb, ota.ab`。
用户确认安装结果广播：`org.itv.capability.INSTALL_RESULT`。

### 4. OTA 包契约

`manifest.json`：`{"kind":"app|system","version_name","version_code","rollback_index","patch_date":"YYYY-MM-DD",
"notes","payload":[{"file","sha256","size"}]}`；`manifest.sig` 为对 manifest 原始字节的 RSA-SHA256（裸签名，PKCS#1 v1.5）；
`payload/<file>`。错误码：`E_PARSE / E_SHA256 / E_SIGNATURE / E_ROLLBACK_INDEX_TOO_LOW / E_PATCH_DATE_TOO_OLD /
E_RECOVERY_DENIED / E_INSTALL`。

### 5. Repack 配方与输出

配方：`{soc,input,verity,remove[],disable_launcher[],inject:{priv_app[],permissions_xml},keylayout,prop_overrides{},
init_delay[]}`。输出：镜像 + `change_manifest.json` + `restore_stock.json` + `FLASH.txt`。
失败错误码：`E_INPUT / E_NOT_EXT4 / E_SPARSE / E_WRITE / E_VERIFY / E_FSCK / E_SIZE / E_VERITY_LOCKED / E_RECIPE`。

### 6. 诊断包（`itv_diag.py`）

zip 内 `probe.json / route.json / compat.json / logs/* / info.json / manifest.json`；MAC、serial、android_id 等标识符
只保留 SHA-256 前 8 位（`mac-xxxxxxxx` / `h-xxxxxxxx`），上传默认关闭。

### 7. 按键重映射

prefs `itv_keymap`：`"178=source;82=apps"`；或 `itv_keymap.xml`：`<key code="KEYCODE_TV_INPUT" action="source"/>`；
动作：`source / apps / settings / none`（`none` 禁用默认）。
