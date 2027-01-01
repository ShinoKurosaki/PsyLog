# PsyLog

**Local-first Personal Medication & Pharmacology Management** — 基于 Kotlin Multiplatform 与 Compose Multiplatform 构建的个人药物管理、药代动力学曲线分析与结构化报告软件（支持 **Android** 与 **Windows Desktop**）。

> **免责声明**：PsyLog 仅用于个人用药记录、数据观察与药代动力学模型展示，不提供自动诊断、处方建议或临床剂量决策，不能替代执业医师与药师的专业判断。

---

## 核心特性

- **Local-first 双数据库架构**：基于 SQLDelight 物理分离个人记录库（`personal.sqlite`）与药物资料目录库（`drug_catalog.sqlite`），无跨库外键、以稳定 UUID 关联，更新目录不破坏历史记录。
- **用药记录、计划与审计**：支持自定义服药日期时间、用药计划版本修订与不可变修改审计日志；同步记录药效/不良反应观察与检查体征。
- **专业药代动力学引擎（`:engine:pk-engine`）**：
  - 底层采用 **Dormand-Prince RK45** 自适应步长常微分方程（ODE）数值求解器。
  - 支持 1/2/3 室模型、一级/零级/转运室（Transit）吸收、活性代谢物链、米氏非线性消除、体重异速缩放、PopPK 蒙特卡洛置信带、**说明书 NCA 参数自动反推与四档分级降级**。
  - 支持录入真实血药化验浓度并进行 **MAP 贝叶斯个体化校准**。
  - 多药实时叠加曲线、整点时钟刻度、点击/拖动十字准星读数，以及用药与药效事件同轴标记。
- **Markdown 报告与快照引擎（`:engine:report-engine`）**：支持 `{{dose-record:...}}` / `{{pk-curve:...}}` 等结构化数据引用、不可变修订快照、导出前隐私扫描与 `.md` / `.json` 文件导出。
- **数据安全与加密（`:core:security`）**：
  - 敏感个人字段（备注、药效描述、检查值、化验备注、报告正文与快照）采用 **AES-256-GCM**（按列 AAD 绑定）透明加密存储。
  - 主密钥由 **Android Keystore** / **Windows DPAPI** 系统级托管。
  - 支持 **AES-256-GCM + PBKDF2-HMAC-SHA256** 口令加密备份（`.enc.json`）与 SHA-256 完整性验签，以及可选本地应用锁。
- **可扩展药物目录**：内置零硬编码空白框架；支持发布前预置 [bundled_catalog.json](app/shared/src/commonMain/resources/catalog/bundled_catalog.json)、应用内 JSON 导入，以及可选的 **GitHub 自动检查与增量拉取更新**。

---

## 模块结构

```text
PsyLog/
├── app/
│   ├── shared/              # Compose Multiplatform Quiet Ledger UI 与跨平台桥接
│   ├── androidApp/          # Android 入口
│   └── desktopApp/          # Windows / JVM 桌面端入口
├── core/
│   ├── common/              # EntityId、RecordedTime、DecimalAmount、本地时间工具
│   ├── domain/              # 领域模型与 Repository 契约
│   ├── database/            # SQLDelight 双库 Schema 与迁移脚本
│   ├── data/                # SQLDelight Repository 实现与字段透明加密接入
│   └── security/            # AES-256-GCM、PBKDF2、DPAPI/Keystore 托管、应用锁
├── engine/
│   ├── pk-engine/           # RK45 ODE、NCA 反推、PopPK 蒙特卡洛、MAP 贝叶斯校准
│   └── report-engine/       # Markdown 引用解析、快照构建、隐私检查与导出
├── integration/
│   ├── drug-catalog/        # 药物目录 JSON 导入、预置加载与 GitHub 在线更新器
│   ├── import-export/       # 个人数据 JSON 与用药记录 RFC-4180 CSV 导入导出
│   └── backup/              # 本地全量备份、SHA-256 验签与加密恢复、完整性诊断
├── server/                  # 可选 Ktor 服务端（后续同步与选择性发布预留）
└── docs/
    └── drug_catalog_full_template.json  # 全字段药物目录 JSON 参考模板
```

---

## 药物目录数据录入与更新

参考完整模板：[docs/drug_catalog_full_template.json](docs/drug_catalog_full_template.json)。

1. 将整理好的药物词条写入 `app/shared/src/commonMain/resources/catalog/bundled_catalog.json` 并递增 `sourceVersion`。
2. 运行校验测试确保 JSON 格式、CAS 去重与全部 PK 曲线仿真通过：
   ```bash
   ./gradlew :app:shared:jvmTest
   ```
3. 推送至 GitHub `main` 分支后，客户端可在「**药库 → 资料目录 → GitHub 药库更新**」中自动或手动拉取最新版本。

---

## 本地构建与测试

需要 JDK 21 与 Android SDK（用于构建 Android 目标）。

```bash
# 运行全部核心模块单元测试
./gradlew :core:common:jvmTest :core:security:jvmTest :core:database:jvmTest :core:data:jvmTest \
  :engine:pk-engine:jvmTest :engine:report-engine:jvmTest \
  :integration:drug-catalog:jvmTest :integration:import-export:jvmTest :integration:backup:jvmTest \
  :app:shared:jvmTest

# 运行 Windows / JVM 桌面端
./gradlew :app:desktopApp:run

# 构建桌面端独立运行包
./gradlew :app:desktopApp:createDistributable

# 构建 Android Debug APK
./gradlew :app:androidApp:assembleDebug
```

## License

MIT License — 详见 [LICENSE](LICENSE)。
