# Better TV 提交流程

每次完成用户要求的代码修改后，运行相关编译检查、测试和静态检查，检查本次变更，自动生成描述改动的 Git 提交并推送到本仓库的 origin 当前分支。仅提交本次任务涉及的文件。核对远端提交并向用户报告结果。

默认使用 `./gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug` 验证。只有用户明确需要安装包时才打包 APK。
