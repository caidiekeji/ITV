# 参与贡献

## 提交前必须跑

```bash
python3 android/build/gen_icons.py && python3 android/build/build_android.py
python3 -m unittest discover -s tests -p 'test_*.py'
bash scripts/run_java_tests.sh
python3 android/tools/itv/gates/itv_lint.py
python3 android/tools/itv/gates/itv_soc_purity.py
python3 android/tools/itv/sizegate/itv_sizegate.py --tier T1
```

## PR 说明模板（PRD §13.2）

1. **变更文件**：只列本次改动的文件/模块
2. **需求编号 + 3 行说明**：如 `FR-03 / 信号源切换走 TIF provider chain`
3. **验证步骤与预期现象**：命令 + 预期输出（涉及真机的必须注明“未在真机验证”）
4. **预算影响**：APK 体积增减、包数、常驻服务数（`itv-sizegate` 输出）
5. **回滚方式**：revert 或具体步骤

## 规则

- 业务代码（`android/packages/apps/ITV/**`）不出现 SoC/厂商字符串；差异放 `device/itv/<vendor>/<soc>/`
  或 `itv_fallback_hooks.json`（数据）。
- 不引入 AndroidX / Kotlin / 第三方库（L4 要求）；不使用 VectorDrawable；不扩展 multidex。
- 不放宽门禁阈值来让 CI 变绿；确实需要调整预算时单独提 PR 并说明数据。
- device 每个 SoC 目录 ≤300 行；每个 patch 队列总文件 ≤40。
- 任何“已验证/已测试”的表述必须有对应命令输出；没有真机就写“未在真机验证”。
- 密钥：`keys/` 下均为测试密钥，禁止用于生产签名。
