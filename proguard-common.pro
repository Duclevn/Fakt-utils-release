# Fakt-utils distribution rules for shrinking shaded JARs.
#
# This runs after Maven Shade has created the runnable JAR. Shrinking is
# deliberately conservative: ordinary statically unreachable dependency code
# may be removed, while reflection-, ServiceLoader-, registry-, and
# resource-driven libraries are kept intact. Optimization remains disabled.
#
# This file intentionally contains no global warning suppression. The normal
# release wrapper includes proguard-suppressions.pro, while the opt-in
# diagnostic configuration includes this file alone so missing references are
# visible and can be classified before a suppression is added.

-dontoptimize
-dontobfuscate

# Retain real source filenames and line numbers for readable stack traces.
# JAXB and Jackson inspect runtime annotations to bind bundled XML/JSON models.
# Keep them for both application and third-party classes in the shaded JAR.
-keepattributes SourceFile,Signature,InnerClasses,EnclosingMethod,Record,LineNumberTable,RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations,RuntimeVisibleParameterAnnotations,RuntimeInvisibleParameterAnnotations,AnnotationDefault

# Public launch points must match the manifest and JavaFX launcher contract.
-keep class com.facturxutils.cli.FacturxCli { *; }
-keep class com.facturxutils.desktop.FacturxDesktopLauncher { *; }
-keep class com.facturxutils.desktop.FacturxDesktopApp { *; }

# The isolated desktop worker is launched by class name from the shrunk
# JAR. Keep only its entry point and protocol enums/records required by the
# streaming boundary; ordinary worker implementation members remain shrinkable.
-keep class com.facturxutils.desktop.worker.InvoiceWorkerMain { public static void main(java.lang.String[]); public static int run(java.nio.file.Path); public static int run(java.lang.String[]); }
-keep enum com.facturxutils.desktop.worker.WorkerOperation { *; }
-keep enum com.facturxutils.desktop.worker.WorkerStatus { *; }

# The reusable core facade and value types are a public API and also contain
# resource/Jackson boundaries. Preserve the complete API in shrunk JARs.
-keep class com.facturxutils.core.** { *; }

# EnumMap requires the runtime enum marker and constants of the project enums.
-keep class com.facturxutils.** extends java.lang.Enum { *; }

# JavaFX selects the toolkit, platform backend, CSS machinery, and rendering
# implementation by name at runtime.
-keep class javafx.** { *; }
-keep class com.sun.javafx.** { *; }
-keep class com.sun.glass.** { *; }
-keep class com.sun.prism.** { *; }
-keep class com.sun.scenario.** { *; }
-keep class com.sun.marlin.** { *; }
-keep class com.sun.pisces.** { *; }
-keep class com.sun.openpisces.** { *; }

# These libraries create enum constants, providers, validators, converters, or
# executors through reflection, ServiceLoader descriptors, and registries.
-keep class com.fasterxml.jackson.** { *; }
-keep class com.helger.** { *; }
-keep class net.sf.saxon.** { *; }
-keep class org.xmlresolver.** { *; }
-keep class org.verapdf.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class org.glassfish.jaxb.** { *; }
-keep class org.eclipse.angus.** { *; }
-keep class org.mozilla.** { *; }
-keep class org.xbill.** { *; }
-keep class org.slf4j.** { *; }
-keep class org.apache.commons.logging.** { *; }

# phlox fills its Visualize templates through JMustache, which reads the
# phlox model (kept with com.helger above) by reflection.
-keep class com.samskivert.mustache.** { *; }
# phlox draws the payment QR code with ZXing, whose hints live in an EnumMap;
# EnumMap and EnumSet read the enum constants by reflection.
-keep class com.google.zxing.** extends java.lang.Enum { *; }
-keep class org.commonmark.** extends java.lang.Enum { *; }

  # Mustangproject creates PDF/A XMP through XMPBox's annotated public schema
  # fields. Preserve the complete model: shrinking those fields leaves the
  # runtime property map empty and causes metadata generation to fail.
  -keep class org.apache.xmpbox.** { *; }

# JAXB models used by UBL-to-CII (UBL 2.1), CII-to-UBL (UBL 2.3), CII
# validation/conversion, and Jakarta APIs are reflectively inspected.
-keep class un.unece.** { *; }
-keep class oasis.names.**_21.** { *; }
-keep class oasis.names.**_23.** { *; }
-keep class jakarta.** { *; }
