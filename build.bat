@echo off
cd /d "%~dp0"
set JDK=C:\Program Files\Java\jdk-25.0.3\bin
set CP=lib\commons-net.jar;lib\jsch-0.1.55.jar;lib\smbj-0.13.0.jar;lib\asn-one-0.6.0.jar;lib\slf4j-api-2.0.13.jar;lib\slf4j-nop-2.0.13.jar;lib\mbassador-1.3.0.jar;lib\bcprov-jdk18on-1.75.jar
if not exist build\classes mkdir build\classes
"%JDK%\javac.exe" -encoding UTF-8 -cp "%CP%" -d build\classes src\ftpmanager\*.java
if errorlevel 1 goto :eof
"%JDK%\jar.exe" --create --file FTPManager.jar --manifest build\META-INF\MANIFEST.MF -C build\classes .
echo Build complete: FTPManager.jar
