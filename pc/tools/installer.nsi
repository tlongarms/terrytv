; Installs for the current user only, so Windows doesn't ask for an administrator.
Unicode true
!include MUI2.nsh
Name "TerryTV"
OutFile "${OUT}"
InstallDir "$LOCALAPPDATA\Programs\TerryTV"
RequestExecutionLevel user
SetCompressor /SOLID lzma
!define MUI_ICON "${ICON}"
!define MUI_UNICON "${ICON}"
!define KEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\TerryTV"
!insertmacro MUI_PAGE_INSTFILES
!define MUI_FINISHPAGE_RUN "$INSTDIR\TerryTV.exe"
!define MUI_FINISHPAGE_RUN_TEXT "Open TerryTV"
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "English"

; The files can't be replaced while TerryTV is running.
!macro CLOSED un
Function ${un}WaitClosed
  again:
  FindWindow $0 "SunAwtFrame" "TerryTV"
  IntCmp $0 0 done
  MessageBox MB_RETRYCANCEL|MB_ICONINFORMATION "TerryTV is open. Close it, then press Retry." /SD IDCANCEL IDRETRY again
  Quit
  done:
FunctionEnd
!macroend
!insertmacro CLOSED ""
!insertmacro CLOSED "un."

Section
  Call WaitClosed
  ; An older version's parts would otherwise be loaded alongside the new ones.
  RMDir /r "$INSTDIR\app"
  RMDir /r "$INSTDIR\jre"
  SetOutPath "$INSTDIR"
  File /r "${SRC}\*"
  WriteUninstaller "$INSTDIR\Uninstall.exe"
  CreateShortcut "$SMPROGRAMS\TerryTV.lnk" "$INSTDIR\TerryTV.exe"
  CreateShortcut "$DESKTOP\TerryTV.lnk" "$INSTDIR\TerryTV.exe"
  WriteRegStr HKCU "${KEY}" "DisplayName" "TerryTV"
  WriteRegStr HKCU "${KEY}" "DisplayVersion" "${VERSION}"
  WriteRegStr HKCU "${KEY}" "Publisher" "TerryTV"
  WriteRegStr HKCU "${KEY}" "DisplayIcon" "$INSTDIR\TerryTV.exe"
  WriteRegStr HKCU "${KEY}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKCU "${KEY}" "UninstallString" '"$INSTDIR\Uninstall.exe"'
  WriteRegDWORD HKCU "${KEY}" "NoModify" 1
  WriteRegDWORD HKCU "${KEY}" "NoRepair" 1
SectionEnd

; Settings and favourites in %APPDATA%\TerryTV are kept, for a later reinstall.
Section "Uninstall"
  Call un.WaitClosed
  RMDir /r "$INSTDIR\app"
  RMDir /r "$INSTDIR\jre"
  Delete "$INSTDIR\TerryTV.exe"
  Delete "$INSTDIR\libmpv-2.dll"
  Delete "$INSTDIR\FONT-LICENSE-IBM-Plex.txt"
  Delete "$INSTDIR\Uninstall.exe"
  RMDir "$INSTDIR"
  Delete "$SMPROGRAMS\TerryTV.lnk"
  Delete "$DESKTOP\TerryTV.lnk"
  DeleteRegKey HKCU "${KEY}"
SectionEnd
