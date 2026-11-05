# AGENTS.md

## AI 开发历史与文档管理

- AI 历史按功能主题归档：已有同主题记录时优先追加独立小节，只有相对独立的新主题才在 docs/ai-history/ 新增 Markdown，按 YYYY-MM-DD-任务名称.md 命名并更新索引。
- 每份记录至少包含任务目标、修改内容、实际测试及结果、遗留问题。区分已执行验证、旧记录和计划步骤，不虚构测试或实验结果。
- 同一功能的修复与扩展不反复新增碎片文件；必要更正注明原因。按用户要求归并旧文档时，保留原任务日期、技术要点、实际验证及历史限制，更新索引与引用后移除被合并文件。
- 不在项目根 README.md 追加 AI 工作日志。根 README 保留原始项目说明；只有项目使用方法、技术栈、目录结构等公共信息发生实质变化时，才考虑更新，并明确说明修改原因。
- 不记录密码、Token、API Key 或其他敏感信息。
- 新增数据集、模型能力或调整训练选项契约时，同步维护 docs/guides/adding-datasets.md 及相关测试；区分实际支持与未来示例。
- docs/ai-history/ 中的历史 Markdown 纳入正常 Git 版本管理，不为其添加忽略规则；提交仍须遵循用户授权，记录文档不代表获准自动 commit 或 push。

- 对既有工作的延续，优先在对应历史 Markdown 按时间追加独立小节，保留原有准确内容；无法合理归类时再新增记录并更新索引。

## 通用开发规范
Behavioral guidelines to reduce common LLM coding mistakes. Merge with project-specific instructions as needed.

**Tradeoff:** These guidelines bias toward caution over speed. For trivial tasks, use judgment.

### 1. Think Before Coding

**Don't assume. Don't hide confusion. Surface tradeoffs.**

Before implementing:
- State your assumptions explicitly. If uncertain, ask.
- If multiple interpretations exist, present them - don't pick silently.
- If a simpler approach exists, say so. Push back when warranted.
- If something is unclear, stop. Name what's confusing. Ask.

### 2. Simplicity First

**Minimum code that solves the problem. Nothing speculative.**

- No features beyond what was asked.
- No abstractions for single-use code.
- No "flexibility" or "configurability" that wasn't requested.
- No error handling for impossible scenarios.
- If you write 200 lines and it could be 50, rewrite it.

Ask yourself: "Would a senior engineer say this is overcomplicated?" If yes, simplify.

### 3. Surgical Changes

**Touch only what you must. Clean up only your own mess.**

When editing existing code:
- Don't "improve" adjacent code, comments, or formatting.
- Don't refactor things that aren't broken.
- Match existing style, even if you'd do it differently.
- If you notice unrelated dead code, mention it - don't delete it.

When your changes create orphans:
- Remove imports/variables/functions that YOUR changes made unused.
- Don't remove pre-existing dead code unless asked.

The test: Every changed line should trace directly to the user's request.

### 4. Goal-Driven Execution

**Define success criteria. Loop until verified.**

Transform tasks into verifiable goals:
- "Add validation" → "Write tests for invalid inputs, then make them pass"
- "Fix the bug" → "Write a test that reproduces it, then make it pass"
- "Refactor X" → "Ensure tests pass before and after"

For multi-step tasks, state a brief plan:
```
1. [Step] → verify: [check]
2. [Step] → verify: [check]
3. [Step] → verify: [check]
```

Strong success criteria let you loop independently. Weak criteria ("make it work") require constant clarification.

---

**These guidelines are working if:** fewer unnecessary changes in diffs, fewer rewrites due to overcomplication, and clarifying questions come before implementation rather than after mistakes.

## 本地服务进程管理

- 启动服务前检查目标端口和已有进程来源，不得停止、重启或覆盖用户通过 IDE 或其他方式自行启动的服务。
- 记录本次任务启动的终端会话、PID、创建时间、启动命令及子进程，避免按端口号或进程名称猜测归属。
- 完成开发、测试和联调后，优先通过原终端正常停止本次服务；必要时只终止已核实属于本次任务且身份仍匹配的进程及子进程。
- 不使用按 java.exe、python.exe、node.exe 等名称批量结束进程的命令；无法确认归属的进程保留并报告。
- 最终核对本次进程均已退出，报告目标端口状态，不留下本次任务自行启动的常驻服务，不清理用户环境或无关程序。
