# 面试官简历筛选系统

这个项目已经重构为前后端分离架构，并且支持“规则评分 + 大模型语义评分”的混合模式。
它的核心目标不是帮候选人优化简历，而是帮助面试官和招聘负责人更快完成初筛、排序、风险识别和面试准备：

- 前端：`Vue 3` + `Vite`
- 后端：`Spring Boot`
- 核心能力：PDF 简历读取、规则化打分、JD 匹配、大模型语义评分、筛选结论生成、CSV/JSON 导出
- 配置能力：评分指标权重可人工配置，并可通过前端页面保存

## 项目结构

- `frontend/`：Vue3 前端
- `src/main/java/`：Spring Boot 后端
- `config/scoring_config.json`：评分配置文件
- `resumes/`：待分析的 PDF 简历目录
- `outputs/`：评分结果输出目录
- `doc/`：接口文档和官方示例代码

技术方案文档：

- [doc/技术方案.md](/e:/ALL_Myproject/VSCode/Resume/doc/技术方案.md)

## 后端能力

后端提供 REST API：

- `GET /api/config`：读取当前评分配置
- `PUT /api/config`：保存评分配置
- `POST /api/score`：上传简历并执行评分

评分结果会输出：

- `outputs/resume_scores.csv`
- `outputs/resume_scores.json`

## 筛选逻辑

当前后端采用“规则评分 + 大模型评分”两套能力组合，并最终服务于面试官筛选：

- `education`：教育背景
- `experience`：经验经历
- `skills`：技能匹配
- `projects`：项目经历
- `certifications`：证书认证
- `achievements`：成果奖项
- `completeness`：简历完整度
- `job_match`：岗位匹配度
- `llm_scoring`：大模型语义评分配置

说明：

- 规则评分负责稳定性、可解释性和基础筛选。
- 大模型评分负责语义理解，例如项目含金量、技能和 JD 的真实匹配度、简历表达质量、是否值得投入面试时间。
- 系统最终会输出筛选结论、面试优先级、风险等级、候选人快照、面试关注项和建议追问问题。
- 各维度权重支持人工修改，修改后会保存回 [scoring_config.json](/e:/ALL_Myproject/VSCode/Resume/config/scoring_config.json)。

## 大模型接入说明

当前项目已经接入讯飞星火兼容接口，参考了本地 `doc/` 目录里的示例实现。

后端会优先读取下面这些环境变量：

- `SPARK_ENDPOINT`
- `SPARK_MODEL`
- `SPARK_APP_ID`
- `SPARK_API_KEY`
- `SPARK_API_SECRET`
- `SPARK_API_PASSWORD`
- `SPARK_TEMPERATURE`
- `SPARK_MAX_TOKENS`
- `SPARK_TIMEOUT_SECONDS`

默认值：

- `SPARK_ENDPOINT=https://spark-api-open.xf-yun.com/v2/chat/completions`
- `SPARK_MODEL=x1`

鉴权规则：

- 如果配置了 `SPARK_API_PASSWORD`，后端会优先用它做 `Bearer` 鉴权。
- 如果没有配置 `SPARK_API_PASSWORD`，后端会自动使用 `SPARK_API_KEY:SPARK_API_SECRET` 组合做 `Bearer` 鉴权。

PowerShell 示例：

```powershell
$env:SPARK_APP_ID="你的APPID"
$env:SPARK_API_KEY="你的APIKey"
$env:SPARK_API_SECRET="你的APISecret"
$env:SPARK_MODEL="x1"
mvn spring-boot:run
```

如果你使用的是口令模式，也可以这样：

```powershell
$env:SPARK_APP_ID="你的APPID"
$env:SPARK_API_PASSWORD="你的APIPassword"
mvn spring-boot:run
```

注意：

- 为了安全，建议只通过环境变量注入密钥，不要把真实密钥写进 Git 仓库。
- 如果未配置星火鉴权信息，系统会自动跳过大模型评分，仍然保留规则评分能力，不会导致整个评分流程失败。

## 后端启动

要求：

- Java 17
- Maven 3.9+

推荐直接使用 Maven 启动，因为它会使用 Maven 配置好的 Java 17：

```bash
mvn spring-boot:run
```

默认端口：

```text
http://127.0.0.1:18080
```

如果 18080 被占用，可以这样启动：

```bash
mvn spring-boot:run -Dspring-boot.run.arguments="--server.port=18081"
```

如果你要走命令行评分模式，也可以：

```bash
mvn spring-boot:run -Dspring-boot.run.arguments="--app.cli=true --app.jd-file=jd.txt"
```

## 前端启动

要求：

- Node.js 16+

进入前端目录：

```bash
cd frontend
npm install
npm run dev
```

默认前端地址：

```text
http://127.0.0.1:5173
```

前端已配置代理，会自动把 `/api` 请求转发到后端 `18080` 端口。

如果后端改成了别的端口，可以在 `frontend/` 目录下新建 `.env.development`，例如：

```bash
VITE_API_PROXY_TARGET=http://127.0.0.1:18080
```

## 使用方式

1. 启动后端
2. 启动前端
3. 在前端页面中：
   - 配置评分指标权重
   - 配置是否启用大模型评分以及对应权重
   - 粘贴岗位 JD
   - 上传 PDF 简历
   - 查看排序、筛选结论、风险提示和详细筛选报告

如果不上传新文件，系统会直接分析 `resumes/` 目录中的 PDF 简历。

## 输出结果说明

`resume_scores.csv` 会包含：

- 排名
- 简历文件名
- 筛选结论
- 面试优先级
- 风险等级
- 总分
- 综合等级
- 岗位匹配度
- 大模型语义分
- 估算工作年限
- JD 关键词命中
- 各规则维度分数

`resume_scores.json` 会额外包含：

- 筛选概览
- 候选人快照
- 硬性条件判断
- 候选人评语
- 优势亮点
- 风险提示
- 面试关注项
- 建议追问问题
- 推进建议
- 大模型分析

其中“大模型分析”包含：

- 是否启用
- 服务商
- 模型
- 语义分
- 总结
- 岗位匹配总结
- 模型建议结论
- 优势
- 风险
- 推进建议
- 面试关注项
- 建议追问
- 推理
- 错误信息

## 说明

- 当前版本适合做简历初筛、排序、面试前准备和人工复核前的预评估。
- 大模型评分会提升语义理解能力，但仍建议结合人工判断使用。
- 如果后续你还要继续升级，可以在当前后端上增加多模型切换、流式返回、面试记录沉淀和面试评分回写等功能。

## 火山引擎接入说明

当前版本已经支持两种大模型提供商：

- `spark`：讯飞星火
- `volcengine`：火山引擎方舟 OpenAI 兼容接口

切换规则：

- 如果显式配置了 `LLM_PROVIDER`，就按这个值走
- 如果没有配置 `LLM_PROVIDER`，但配置了 `VOLCENGINE_API_KEY` 和 `VOLCENGINE_MODEL`，系统会自动走火山引擎
- 否则继续走星火

推荐的火山引擎环境变量：

```powershell
$env:LLM_PROVIDER="volcengine"
$env:VOLCENGINE_API_KEY="你的火山 API Key"
$env:VOLCENGINE_MODEL="你的方舟接入点ID或模型标识"
$env:VOLCENGINE_ENDPOINT="https://ark.cn-beijing.volces.com/api/v3/chat/completions"
mvn spring-boot:run
```

说明：

- `VOLCENGINE_API_KEY` 一般就是类似 UUID 的字符串
- `VOLCENGINE_MODEL` 不是 API Key，需要单独填写火山方舟里的接入点 ID 或模型标识
- 后端日志里会打印 `provider / model / endpoint`，可以直接看是否已经切到火山
