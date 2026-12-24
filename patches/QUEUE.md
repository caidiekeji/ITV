# Patch queue policy (PRD §10.1)

- Patch files must live under `patches/aosp-<ver>/`, one queue per AOSP major version (9, 11, 13).
- The **total number of patch files across all queues must stay <= 40** (checked by `itv-sizegate`).
- AOSP sources are never edited in place by this repository; each patch is a unified diff
  against a tagged AOSP release, applied with `git am` after `repo sync`.
- Prefer product overlays (`device/itv/*/overlays`, `PRODUCT_PACKAGE_OVERLAYS`) and RRO over patches.

## Current queue: 0 patch files

No patch file is submitted because none could be generated against a real AOSP tree and compiled
in this repository's CI; shipping an unbuilt diff would violate the "build first, then claim"
rule. Changes that ITV needs from AOSP are either already covered by overlays/product variables
(see `device/itv/common` and `device/itv/<vendor>/<soc>`) or tracked below as planned work:

| Planned change | Target | Where it would go |
|----------------|--------|-------------------|
| default HOME / provision 替换 | AOSP 9/11/13 | 已由 `ITVLauncher` 的 `overrides` + product overlays 覆盖，无需 patch |
| 开机动画 <=2s | AOSP 9/11/13 | `device/itv/common/overlays`（资源 overlay），待真机验证 |
| `ro.itv.*` 属性注入 | AOSP 9/11/13 | `device/itv/*/init.itv.rc` + product props，无需 patch |
| 二级启动失败计数回滚 | AOSP 11+ | `bootable/recovery-itv` 或 `vendor/itv`，BSP 相关，未实现 |

`patches/aosp-{9,11,13}/README.md` each repeat this status so the empty queues are explicit.
