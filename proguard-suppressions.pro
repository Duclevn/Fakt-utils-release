# Release-only compatibility suppressions.
#
# These filters cover only the optional integrations, platform adapters, test/tooling classes,
# and legacy XML/logging bridges identified in those warnings. The diagnostic
# configuration intentionally omits this file so new missing references remain
# visible. No -dontnote rule is required: duplicate-library and dynamic-access
# notes are informational and the ProGuard build succeeds with them enabled.

# Optional HTTP compression and native/platform adapters.
-dontwarn android.content.**
-dontwarn android.net.**
-dontwarn com.aayushatharva.brotli4j.**
-dontwarn com.github.luben.zstd.**
-dontwarn com.sun.jna.**
-dontwarn java.lang.invoke.**
-dontwarn org.conscrypt.Conscrypt
-dontwarn sun.net.spi.nameservice.**

# Optional JAXB/FastInfoset, Relax NG/Jing, XML-pull, and Xerces integrations.
-dontwarn com.sun.msv.**
-dontwarn com.thaiopensource.**
-dontwarn com.sun.xml.fastinfoset.**
-dontwarn org.jvnet.fastinfoset.**
-dontwarn org.jvnet.staxex.**
-dontwarn org.relaxng.datatype.**
-dontwarn org.xmlpull.**
-dontwarn org.gjt.xpp.**
-dontwarn org.apache.xerces.**
-dontwarn javax.media.jai.**

# Optional servlet, native-image, scripting, and legacy XML model adapters.
-dontwarn jakarta.servlet.**
-dontwarn javax.servlet.**
-dontwarn javax.xml.bind.**
-dontwarn org.graalvm.nativeimage.hosted.**
-dontwarn org.python.**
-dontwarn com.helger.ubl20.**
-dontwarn com.helger.ubl25.**
# phive-rules 4.6.x shared UBL helper references UBL versions that no bundled rule set uses.
-dontwarn com.helger.ubl22.**
# Only the schemas of UBL 2.3 are packaged (facturx-desktop/pom.xml).
-dontwarn com.helger.ubl23.**
-dontwarn com.helger.ubl24.**
-dontwarn org.verapdf.gf.model.impl.sa.**
-dontwarn org.verapdf.wcag.algorithms.**

# Optional DOM4J XPath/pull-parser, JLine, and logging bridges.
-dontwarn jline.**
-dontwarn org.jaxen.**
-dontwarn org.apache.avalon.**
-dontwarn org.apache.log.**
-dontwarn org.apache.log4j.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.apache.commons.compress.**

# Optional tooling and test-only classes retained by third-party shaded JARs.
-dontwarn org.apache.tools.ant.**
-dontwarn org.junit.**
-dontwarn junit.framework.**
-dontwarn edu.umd.cs.findbugs.annotations.**
-dontwarn com.helger.unittest.**
-dontwarn lombok.**

# Optional provider/tooling classes that remain in shaded JARs but reference
# the absent integrations above. These source filters also cover the small
# set of inconsistent legacy members reported by ProGuard; the active
# conversion path uses the versioned CII/UBL API directly.
-dontwarn com.thoughtworks.qdox.ant.**
-dontwarn com.thoughtworks.qdox.junit.**
-dontwarn net.sf.saxon.gizmo.JLine2Talker**
-dontwarn org.apache.commons.logging.impl.**
-dontwarn org.mustangproject.CII.CIIToUBL
# Mustang's own visualizer needs Apache FOP, which is excluded: the app
# visualizes with phlox and keeps Mustang for the Factur-X export only.
-dontwarn org.mustangproject.ZUGFeRD.ZUGFeRDVisualizer**
-dontwarn org.mustangproject.ZUGFeRD.ValidationLogVisualizer**
-dontwarn org.mustangproject.ClasspathResolverURIAdapter**
# ph-commons 12 (needed by phlox's ph-pdf-layout) keeps a GraphViz helper for
# the optional ph-graph module, which nothing here uses.
-dontwarn com.helger.commons.graph.GraphVizHelper
-dontwarn org.xbill.DNS.config.**
