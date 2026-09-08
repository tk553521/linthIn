# 文字输入问题审核与修复

审核日期：2026-09-07 至 2026-09-08。审核基线：`074a1ce`，本报告针对“很多文字打不出来”的输入链路，修复位于当前工作区。

## 已确认的问题

| 优先级 | 复现与影响 | 修复 |
| --- | --- | --- |
| P1 | 原库只有 2,607 条字词、1,484 个不同单字，缺少“猫、码、邮、箱、吕、婷、悦、鑫”等独立字条；部分字只存在于词组中，无法单独选择。 | 保留原库，加入官方 Unicode 17.0.0 的 44,357 字补充库，覆盖全部 8,105 个通用规范汉字。 |
| P1 | 输入 `xi` 时，30 个候选全部被更高频的长拼音预测词占据，原库 12 个 `xi` 单字均被挤出；`ji` 的 18 个单字也有同样问题。展开网格仍是相同的 30 项。 | 相同输入覆盖长度下，完整拼音命中排在补全词前；候选条、展开网格均滚动加载后续候选，每页 60 项。 |
| P1 | `nanguole` 选“难过”只消费前 4 个字母，错误留下 `uole`；`qunianle`、`binguanle` 也因最长音节贪心切分出现错误余串。整句组词会漏掉这些词。 | 根据输入子串直接查询字典词边，使用实际匹配的字母数消费；显示分词可以回退到完整音节路径。 |
| P1 | 输入 `xinguan`，`xing` 吞掉下一个音节的 `g`，余下 `uan` 无法继续转换；121 个 `xing` 候选排在 `xin` 前，“信”落到第 3 页。`yinguo` 的“银”也被挤到第 5 页。 | 优先选择余串还能继续拼音输入的候选，兼容末尾未完成的音节；不可继续的候选保留作纠错回退。 |
| P1 | 九宫格先截断全局候选，再过滤所选音节，低频同音字消失；`wo'bao` 的旧回退还允许直接选择后面的“包”，吞掉尚未选择的 `wo`。 | 先按锁定音节查询，再分页；仅提供从开头消费的字词，部分选词保留余串及余下音节选择。 |
| P1 | 九宫格链在最后才截断结果，中间穷举所有组合；20 个 `2` 就有超过 60 万条完整链，输入变长会卡住主线程。 | 在扩展过程中限制每个位置的候选状态，最多 256 条；保留较优拼音链，默认展示 24 项。 |
| P1 | 部分选词时，提交汉字和重建余串之间的编辑器选区回调可能清掉内部输入状态。 | 使用批编辑合并操作，保护提交期间的回调；失败提交不清空输入，不学习。 |
| P2 | `lve/nve` 查不到旧库中的 `lue/nue`，`en` 缺“嗯”；按 UTF-16 长度判定单字会漏掉扩展汉字。 | 统一 `ü/v` 与 `lue/lve`、`nue/nve`，补全音节及读音；单字识别和字数判断按 Unicode 码点。 |
| P2 | 邮件主题被误当成地址字段，无法输入中文。 | 主题采用普通文本策略，邮件地址、网址、密码等原有字段规则继续独立处理。 |
| P2 | 全键盘学习记录只按九宫格数字键召回，会混入数字相同、实际拼音不同的词。 | 全拼召回先按规范化拼音过滤；九宫格锁定时统一校验候选的逐字读音和音节边界。 |

二次审核还确认了锁定音节的边界问题：只去掉分隔符比较会把 `xi'an` 与单字 `xian` 混淆；只检查字数也无法区分 `wa'nan` 和“晚安”的 `wan'an`。引擎、整句候选和学习候选共用逐字音节匹配，防止不同读音通过其他候选层重新混入。

## 代码与数据

- [PinyinEngine.kt](../app/src/main/java/com/linthin/pinyinime/engine/PinyinEngine.kt)：候选顺序、前缀消费、九宫格锁定检索和有界音节搜索。
- [SentenceComposer.kt](../app/src/main/java/com/linthin/pinyinime/engine/SentenceComposer.kt)：按字典词构建完整输入路径。
- [PinyinImeService.kt](../app/src/main/java/com/linthin/pinyinime/PinyinImeService.kt)：滚动分页、提交、余串和学习候选过滤。
- [PinyinDictionary.kt](../app/src/main/java/com/linthin/pinyinime/engine/PinyinDictionary.kt)、[PinyinIndex.kt](../app/src/main/java/com/linthin/pinyinime/engine/PinyinIndex.kt)、[PinyinNormalizer.kt](../app/src/main/java/com/linthin/pinyinime/engine/PinyinNormalizer.kt)：字库合并、拼写兼容和扩展汉字。
- 数据来源、许可、SHA-256、生成方法和覆盖量见 [dictionary-data.md](dictionary-data.md)。数据已经打包，运行及测试不需要联网。

## 验证范围

新增检查同时覆盖“字库有记录”和“引擎能返回可选择候选”：遍历全部补充单字读音，验证全拼与锁定九宫格的候选可达性；另测候选实际滚动加载、提交、音节边界、编辑器回调、规范字覆盖以及 64 位歧义输入。

2026-09-08 最终执行：

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --console=plain
python tools/generate_unihan_dict.py --unihan-zip .gradle/unihan/Unihan-17.0.0.zip --check
git diff --check
```

| 检查 | 结果 |
| --- | --- |
| 单元测试 | 16 个测试类，151 项通过，0 失败、0 错误、0 跳过；最终整套测试实际重新执行。 |
| Android Lint | 0 errors，7 个既有 warnings：`ApplySharedPref` ×2、`GradleDependency` ×4、`InflateParams` ×1。 |
| Debug 构建 | `BUILD SUCCESSFUL`；APK 为 `app/build/outputs/apk/debug/app-debug.apk`，6,196,729 字节，2026-09-08 00:24（北京时间）生成。 |
| 字库生成一致性 | 固定上游压缩包、读音文件和生成结果的摘要校验通过；`--check` 逐字节一致。 |
| APK 内数据 | 已直接读取 APK，确认补充字库及完整 Unicode 许可证均存在，摘要与来源清单一致。 |
| 差异格式检查 | `git diff --check` 通过。 |

APK SHA-256：`7e6cfbfbb9f741045a7a5b22a89f63f2ff51b742eed788e5fe759c5d84390e73`。

测试报告见 `app/build/reports/tests/testDebugUnitTest/index.html`，Lint 报告见 `app/build/reports/lint-results-debug.html`。候选条和网格的回归实际滚动 RecyclerView，等待异步列表更新，验证追加后的可见位置保持，并通过第 101 个候选的 ViewHolder 点击完成上屏。批编辑测试会在提交中途强制触发选区回调；音节锁定测试包含真实整句组合层。

真实词库复测中，`xinguan` 的“信”从第 125 位回到第 4 位，`linguan` 的“临”从第 222 位回到第 3 位，`yinguo` 的“银”从第 282 位回到第 6 位。`sange` 的“三个”仍为第 1 位。

宿主机抽样性能检查（i9-13900K、Windows 11、JDK 17，少量暖机）中，`xi`、`ji`、九宫格 `74` 查询中位耗时约 0.7–1.4ms，64 位 `2` 的音节搜索约 6.7ms；首次资产解析与索引构建合计约 218ms。这些数字用于排查扩库后的明显计算退化，不代表真机速度。

本机 `adb devices -l` 无在线设备。本轮设备级触摸、真实应用的输入连接和低性能手机上的响应速度未实测；已有 [界面验收清单](ui-verification.md) 仍需真机复核。

补充字库覆盖汉字读音，整词预测仍依赖已有高频词库、整句组合和本地学习。全键盘当前提供自动音节切分，尚无专用的拼音分隔符按键。扩展汉字能否显示字形还取决于目标 Android 的字体。
