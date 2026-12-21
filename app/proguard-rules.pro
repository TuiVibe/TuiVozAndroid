# Project-specific R8/ProGuard rules.
# R8 full mode is the AGP default; keep rules stay narrow because the app
# parses JSON manually and does not use reflection-based serialization.
# Add rules here only for classes accessed via reflection/JNI by name.

