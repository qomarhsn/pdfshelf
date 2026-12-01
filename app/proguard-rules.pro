# PDFshelf R8 / ProGuard rules (M8 hardening; ARCHITECTURE Build and release).
#
# R8 runs in full mode (AGP default) with resource shrinking on release. The libraries
# (Compose, Room, DataStore, PdfiumAndroidKt, Guava) ship their own consumer rules, which
# R8 applies automatically, so only the app's own reflective surfaces are listed here.

# Readable stack traces in bug reports: keep line numbers, drop the file-name prefix noise.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# kotlinx.serialization (plugin output): the generated $$serializer classes and the
# Companion.serializer() lookup are reached reflectively (rules from the library's README).
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.qomarhsn.pdfshelf.**$$serializer { *; }
-keepclassmembers class com.qomarhsn.pdfshelf.** {
    *** Companion;
}
-keepclasseswithmembers class com.qomarhsn.pdfshelf.** {
    kotlinx.serialization.KSerializer serializer(...);
}
