@ECHO OFF
SET DIR=%~dp0
java -classpath "%DIR%gradle\wrapper\gradle-wrapper.jar;%DIR%gradle\wrapper\gradle-wrapper-shared.jar;%DIR%gradle\wrapper\gradle-cli.jar" org.gradle.wrapper.GradleWrapperMain %*
