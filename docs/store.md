# ITV 应用商店

## 原则（PRD FR-15）

- 无账号、无个性化推荐、首页无广告；只收录可再分发应用。
- 设备端安装前校验：SHA-256 + APK 签名证书 SHA-256（`ITVStore` 的 `StoreCrypto`）。
- 下载：HTTPS-only + 域名白名单（`store/cdn.json` `cdn_hosts`）+ 可选证书公钥 pin（`tls_pin_sha256`，
  当前为空即不启用 pin）+ 二次校验 + 防降级 + 哈希黑名单（见客户端 `StoreActivity`/`StoreCatalog`）。
- 离线：内置 catalog（`catalog.json` ≤50KB，当前约 12.6KB）+ U 盘导入签名 zip（`out/store/catalog_bundle.zip`）。

## 目录

| 文件 | 说明 |
|------|------|
| `store/apps/*.json` | 24 个种子条目（首发清单：Kodi、VLC、mpv-android、Next Player、Material Files、Simple Gallery、AnkiDroid、RetroArch、PPSSPP、Dolphin、ScummVM、SuperTuxKart、OpenTTD、Vanilla Music、Phonograph、Retro Music、KOReader、Mihon、KDE Connect、WiFiAnalyzer、Breezy Weather、ITV Remote、Simple Calendar、Habitica） |
| `store/catalog.json` | 由 `itv_store_pack.py` 从种子合并生成（确定性排序） |
| `store/catalog.sig` | 对 catalog 原始字节的 RSA-SHA256 签名（`keys/itv_store_private.pem`） |
| `store/cdn.json` | 下载域名白名单、key_id、tls pin |
| `out/store/catalog_bundle.zip` | U 盘导入包：`catalog.json` + `catalog.sig` |

## 当前状态（如实）

- 24 个种子条目**全部 `verified:false`**：`size=0`、`sha256=""`、`url=""`，只有官方页面链接；包名/分类为种子信息。
  未校验的条目设备端不可安装（`itv-compat` 的 `installable` 为空是预期结果）。
- 真实 APK 的下载与校验**尚未执行**（需逐个人工确认官方来源与可再分发许可）。校验工具：
  ```bash
  python3 android/tools/itv/store/itv_store_verify.py --id vlc --apk /path/vlc.apk --url https://github.com/.../vlc.apk
  ```
  该工具会检查 URL 主机是否在白名单、`apksigner verify --print-certs` 证书 SHA-256、`aapt2` 包名/版本/minSdk，
  然后写回 `store/apps/<id>.json` 并置 `verified:true`；之后重跑 `itv_store_pack.py` 重新签名 catalog。
- “自动审核 <5min / 人工 ≤3 工作日 / 下架 48h 生效”是运营流程要求，仓库内只有客户端/打包/校验工具，没有服务端。
