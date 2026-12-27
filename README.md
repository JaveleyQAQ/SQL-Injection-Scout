# SQL Injection Scout

SQL Injection Scout 是一个用于 Burp Suite 的扩展，专为帮助安全研究人员和开发人员检测和分析 SQL 注入漏洞而设计。该扩展提供了丰富的配置选项和直观的用户界面，便于用户自定义扫描和分析过程。

---

## ✨ 新版本亮点（Burp 2026.12+ 原生风格 UI 重构）

- **贴合 Burp Suite 2026.12+ 原生视觉与双主题适配**：基于 `UIManager` 与 Burp 原生主题机制重构界面，自动跟随 Burp **Light / Dark Mode** 切换，告别刺眼高饱和色块。
- **高效紧凑的经典三栏布局**：完整保留「左上主日志 / 右上 Fuzz 结果 / 下方 Request & Response」工作流，压缩顶栏与行高并优先将横向宽度分配给 `Path` 列；底部支持一键 **`Send to Repeater`** 及 **左右 / 上下分屏切换**。
- **顶部常驻快捷控制条**：在 `Logs` 界面即可直接一键启停 **`Scanning: ON / PAUSED`**，并快速切换 **`Scope` / `Proxy` / `Repeater`**，与 `Settings` 配置双向实时同步并自动持久化。
- **日志状态过滤与实时搜索**：新增 `All` / `SQL Error` / `Interesting` / `Scanning` / `Skipped` 状态筛选胶囊、即时关键词搜索与一键 `Clear`（清空历史并同步重置编辑器）。
- **低疲劳 Fuzz 语义高亮**：Fuzz 结果表采用左侧 3px 语义色条 + 柔和行底色 + `Diff` 徽章展示，SQL 报错 / 5xx / 结构性差异 / 忽略项层次清晰。
- **全新双栏 `Settings` 配置页**：移除旧版深色横幅，重组为卡片化参数配置区与统一 6 合 1 词表编辑器（已整合 `Hidden Params`），附内联说明、实时行数统计与自动保存。

---

## ⚠️ 环境与 Burp 版本要求

| 项目 | 要求说明 |
| --- | --- |
| **Burp Suite 最低版本** | **Burp Suite 2024.11 及以上**（基于 Montoya API `2024.11` 构建，不支持 2023 及更早版本或旧版 Legacy Extender API） |
| **Burp Suite 推荐版本** | **Burp Suite 2026.12 及以上**（界面按 Burp 2026.12+ 原生 UI 规范设计，可获得最佳视觉融合与深浅色主题体验） |
| **Burp 版本差异** | 支持 **Professional / Community**；其中 **Dashboard Issue 自动上报** 需 Professional 版，Community 版仍可完整使用 `SQL Scout` 面板的扫描、高亮与筛选功能 |
| **运行 / 构建 JDK** | Burp 2024.11+ 内置 JRE 可直接加载运行；如需自行源码编译构建，本地需 **JDK 21** |

---

## 💯 功能特性

- **被动/主动检测SQL**：支持对除`OPTIONS`外的所有请求的参数进行 `FUZZ` 测试，支持 `XML`、`JSON`、`FORM`等表单数据格式。
- **最小化探测**：通过最小化的 `payload` 探测，减少对目标的影响。
- **`Flag`响应差异分析**：对响应进行 `diff` 分析，自动区分高危报错、有趣差异与无趣响应：
    - **`SQL Error`**：检测到 SQL 语法/数据库报错或时间盲注特征（高危红字标记并上报 Dashboard Issue）
    - **`Interesting`**：检测到值得进一步分析的响应长度或结构性差异
    - **`Scanning`**：正在异步执行 FUZZ 检测中
    - **`Max Params`**：请求参数数量超过配置上限，已跳过扫描
    - **`Skip URL`**：命中配置中绕过的 URL 正则规则
    - **`Clean`**：扫描完成且未发现异常差异
      - **判断原理**：假设页面参数为反射类型，通过比较 `payload` 和 `diff` 的长度，相同则认为无趣。
      - **重复内容过滤**：对有趣差异分组进行进一步分析，出现`6`次以上重复的 `diff` 自动降权为无趣。
      - **结果排序**：根据严重级别与颜色优先级对 Fuzz 结果自动排序展示。
- **自动匹配并标记差异**：在扫描页面的响应中自动匹配 `diff` 结果，默认定位并高亮第一处差异。
- **正则匹配**：正则匹配无需扫描的`URL`
- **内置范围**：支持内置的 `scope` 范围设置。
- **延时扫描**：支持固定抖动+随机抖动发包检测，更精准规避 `WAF`。
- **自定义扫描参数数量**：防止参数过多导致的性能问题或误报，默认`50`
- **🔥 Fuzz隐藏参数SQL注入**: 支持用户在原始请求中追加隐藏参数列表，进行`FUZZ`测试
    - （搭配[CaA](https://github.com/gh0stkey/CaA)使用本插件的`Hidden Params`功能）
- **支持多层嵌套`JSON`**：支持自定义参数名称扫描嵌套 JSON 格式内容（示例：`{"a":"{\"b\":\"1\"}"}`）
- **支持 JSON 数组参数**：完整遍历 JSON 数组与嵌套对象中的所有叶子参数（示例：`{"d":["e","f"]}`）
- **扫描超时兜底**：支持配置 `Scan Timeout`，避免网络异常或超时导致 `Flag` 一直停留在 `Scanning`
- 在`Site map`/`HTTP history`/`Logger`面板添加右键菜单，支持检测站点**单个**与**所有**请求
- **Dashboard 联动**：检测到 SQL 错误时上报至 Burp Suite Issue，并在 `SQL Scout` 标签页显示未读高亮提示
## ✅️ 安装

1. 确保已安装符合版本要求的 [Burp Suite](https://portswigger.net/burp)（**最低 `2024.11+`，推荐 `2026.12+`**），本地源码构建需安装 **JDK 21**。
2. 下载或克隆此项目到本地:
   ```bash
   git clone  https://github.com/JaveleyQAQ/SQL-Injection-Scout.git
   ```
3. 使用 Gradle 构建项目：
   ```bash
   cd SQL-Injection-Scout
   ./gradlew shadowJar
   ```
4. 在 `Burp Suite` 中加载生成的 `JAR` 文件：
    - 打开 `Burp Suite`，导航到 `Extensions` -> `Installed`。
    - 点击 `Add` 按钮，选择生成的 `JAR` 文件（位于 `build/libs` 目录下）。

## 🥰  使用指南

1. 启动 Burp Suite 并确保 SQL Injection Scout 扩展已加载，切换到顶部的 `SQL Scout` 标签页。
2. 切换到 `Settings` 子标签按需调整扫描策略、限速参数与词表（配置实时自动保存）：
   ![SQL Scout Settings](docs/images/ui-settings.jpg)
3. 在 `Logs` 子标签通过顶部快捷控制条启停扫描或切换流量来源（`Scope / Proxy / Repeater`），点击左侧主日志查看右侧 Fuzz 结果与底部 Request / Response 差异定位：
   ![SQL Scout Logs](docs/images/ui-logs.jpg)
## 🔖 待办事项
> 先画饼

- ~~**数据持久化：**~~ 
- ~~**启发式检测**：支持自定义 response 的无趣匹配特征，无需再担心频繁误报。~~ ✅ 
- ~~**不安全的直接对象引用**：检测和报告不安全的直接对象引用。~~ ✅
- **diff 差异面板**：提供更详细的差异分析面板。
- **多处 diff 内容查看**：支持查看响应中多处差异。
- **颜色自定义**：允许用户自定义响应的颜色标记。
- **二次确认注入**：提供二次确认存在注入的条目。
- **性能优化**：进一步优化扫描性能，减少资源消耗。

---
## Q&A
#### 为什么插件没有流量？
1. 确保插件设置中的`Only Scope`（白名单）不为☑️状态。
2. 若要开启`Only Scope`模式，请在`Target`页面`URL view`中右键对应域名，点击`Add to scope`
#### 为什么会部分请求参数缺失？
1. 为了降噪/减少请求，插件将不会扫描同接口的重复参数，有些系统会复用同一个 API 接口，不同功能点只是传不同字参数。在这种场景下，扫描策略是：
- 1. 同一路径下已经fuzz过的参数，不再重复fuzz，已扫描参数以`url path|| parameters a || JSON`存储 。
- 2. 如果下一次请求多了新参数（比如从 abc 变成 abcd），则只对新增的 d 参数生成 fuzz 请求

####  [🔥 Update History Click ME](CHANGELOG.md)

## 联系
如有任何问题或建议，请通过 [JaveleyQAQ@outlook.com](mailto:your.email@example.com) 联系我。

## Start Hitory
[![Star History Chart](https://api.star-history.com/svg?repos=JaveleyQAQ/SQL-Injection-Scout,SQL-Injection-Scout/SQL-Injection-Scout&type=timeline&legend=bottom-right)](https://www.star-history.com/#JaveleyQAQ/SQL-Injection-Scout&SQL-Injection-Scout/SQL-Injection-Scout&type=timeline&legend=bottom-right)