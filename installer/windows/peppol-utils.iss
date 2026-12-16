; Inno Setup 7 script for the self-contained Windows x64 Fakt-utils native desktop folder:
; Fakt-utils.exe (the JavaFX window and the invoice worker in one GraalVM native image), the
; javafx\ DLLs, the emitted shim DLLs and the JDK trust store. The build script supplies
; AppVersion, SourceDir, and OutputDir.

#ifndef AppVersion
  #error AppVersion must be supplied by the build script.
#endif

#ifndef SourceDir
  #error SourceDir must be supplied by the build script.
#endif

#ifndef OutputDir
  #error OutputDir must be supplied by the build script.
#endif

[Setup]
AppId={{B4D0F7B1-AF59-4A3A-BEDC-A48B0E2D0BB3}
AppName=Fakt-utils
AppVersion={#AppVersion}
AppPublisher=Fakt-utils
SetupIconFile=peppol-utils.ico
LicenseFile={#SourceDir}\LICENSE
; A new install goes to Fakt-utils. The AppId is the one of Peppol-utils (the name until 2.3.3), so setup upgrades an
; installed Peppol-utils in place and, as UsePreviousAppDir defaults to yes, keeps its folder.
DefaultDirName={autopf}\Fakt-utils
DefaultGroupName=Fakt-utils
DisableProgramGroupPage=yes
UninstallDisplayName=Fakt-utils
OutputDir={#OutputDir}
OutputBaseFilename=Fakt-utils-{#AppVersion}-windows-x64-setup
SetupArchitecture=x64
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
PrivilegesRequired=admin
Compression=lzma2/ultra64
SolidCompression=yes
; A 256 MB dictionary lets the compressor match content across the large native
; executable and the DLLs. Setup needs that much memory to unpack; the compiler
; needs about 3 GB and runs in its own process.
LZMADictionarySize=262144
LZMAUseSeparateProcess=yes
WizardStyle=modern

; An upgrade does not remove files that the new version no longer ships, so clear
; everything an earlier layout left behind before copying the new files: the
; jpackage application (app\, runtime\, Peppol-utils.cfg and the copied icon) and the
; separate native worker (native-worker\, Peppol-utils-worker.exe) of 1.6.x, and
; javafx\, which the new files refill. Peppol-utils.exe and the shortcuts of the name
; used until 2.3.3 go too, so an upgrade leaves one program with one set of shortcuts.
; Setup has always run in administrative install mode, so {autoprograms} and
; {autodesktop} are the all-users folders the old shortcuts were created in.
; CloseApplications (default yes) also checks [InstallDelete] entries, so a running
; Peppol-utils.exe is found and closed through Restart Manager before it is deleted.
; The user's own settings live outside {app}.
[InstallDelete]
Type: files; Name: "{app}\EULA.txt"
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"
Type: filesandordirs; Name: "{app}\native-worker"
Type: filesandordirs; Name: "{app}\javafx"
Type: files; Name: "{app}\Peppol-utils-worker.exe"
Type: files; Name: "{app}\Peppol-utils.exe"
Type: files; Name: "{autoprograms}\Peppol-utils.lnk"
Type: files; Name: "{autodesktop}\Peppol-utils.lnk"
Type: files; Name: "{app}\*.cfg"
Type: files; Name: "{app}\*.ico"

[Files]
Source: "{#SourceDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\Fakt-utils"; Filename: "{app}\Fakt-utils.exe"; IconFilename: "{app}\Fakt-utils.exe"
Name: "{autodesktop}\Fakt-utils"; Filename: "{app}\Fakt-utils.exe"; IconFilename: "{app}\Fakt-utils.exe"; Tasks: desktopicon

[Tasks]
Name: "desktopicon"; Description: "Create a &desktop shortcut"; GroupDescription: "Additional shortcuts:"; Flags: unchecked

[Run]
Filename: "{app}\Fakt-utils.exe"; Description: "Launch Fakt-utils"; Flags: nowait postinstall skipifsilent
