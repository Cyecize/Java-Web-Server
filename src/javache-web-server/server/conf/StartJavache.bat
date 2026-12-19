@echo off
SETLOCAL

set "SCRIPT_DIR=%~dp0"
set "CLASSPATH=%SCRIPT_DIR%bin\*"
if exist "%SCRIPT_DIR%server\" (
    set "CLASSPATH=%SCRIPT_DIR%server;%CLASSPATH%"
)

set "JVM_OPTS=%JAVACHE_JVM_OPTS% --add-opens java.base/java.time=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util=ALL-UNNAMED --add-opens java.base/java.math=ALL-UNNAMED --add-opens java.base/java.text=ALL-UNNAMED"

java %JVM_OPTS% -cp "%CLASSPATH%" com.cyecize.StartUp %*
ENDLOCAL
