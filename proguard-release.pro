# Standard ProGuard production configuration.
#
# Keep the shared keep/rule set separate from the release-only compatibility
# suppressions so the latter can be audited with the diagnostic configuration.
-include proguard-common.pro
-include proguard-suppressions.pro
