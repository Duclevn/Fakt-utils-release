# Opt-in ProGuard build diagnostics.
#
# This intentionally includes no global -dontwarn or -dontnote rule. Run with
# -Pproguard -Dproguard.diagnostics=true to expose missing-reference warnings
# and notes from the shaded dependency graph. This mode is diagnostic only; it
# must not be used as the release artifact configuration until each warning is
# classified and the required compatibility rule is added deliberately.
-include proguard-common.pro
