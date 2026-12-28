# Android Solid Services — Shared consumer R8/ProGuard rules.
# Packaged into the AAR (consumerKeepRules) and merged into a consuming app's R8 run.
# The library is not minified itself, so this is the only file with rules.

# The IPC models are Parcelable (@CommonParcelize, or a CREATOR of their own) and cross the process
# boundary. AIDL marshalling resolves the CREATOR field, and AGP's default ProGuard files — which
# every AGP release build lists — keep `public static final ** CREATOR` on every Parcelable, so the
# field needs no rule here (a package-scoped copy was subsumed by that default and added nothing).
#
# The models' NAMES have to survive too, which keeping CREATOR does not achieve.
#
# A nested Parcelable is written with Parcel.writeParcelable, which stamps getClass().getName()
# into the parcel for the reader to resolve. Minified, that name is the obfuscated one: the ASS app
# wrote "xt5" for WacAllow inside SolidMetadata, and "by4" for SolidMetadata inside
# SolidSourceReference. A third-party app has no such classes, so unmarshalling threw
# BadParcelableException — meaning every release build broke `head`, `headPublic`, `readContainer`
# and enriched `listContainer` for every consumer, while debug builds worked perfectly.
#
# The same stamping happens for every answer a host sends back: the binders envelope each result
# in a Bundle (IpcEnvelope, putParcelable / putParcelableArrayList), and a Bundle writes the
# RUNTIME class name of whatever it holds — in the writer's process, so the host's build decides
# the name a third-party app has to resolve. Today every enveloped runtime type lives under
# shared.model.**, but the RDF codec types under shared.rdf.** are Parcelable too (they extend
# SolidRDFResource), and a future verb could hand one of those, or any other library Parcelable,
# to the envelope. The rule therefore spans the whole library namespace rather than one package:
# a wider match costs nothing but the names themselves, while a missed class fails only in
# minified builds, as above.
#
# -keepnames (keep, but still allow shrinking) so unused models can still be removed. Measured in
# a minified host app this pins class names only — no fields, no methods.
-keepnames class com.erfangholami.androidsolidservices.** implements android.os.Parcelable

# An app can read a document as a resource type of its own. SolidResourceTypes makes such a type:
#  - A type of the library, and a type that the app registers, has a direct reference to its
#    constructor. It needs no rule.
#  - For each other type, SolidResourceTypes calls Class.getConstructor(...).newInstance(...). R8 does
#    not see this call, thus these rules keep the constructor.
# `extends` covers the types of an app, in each package. The signatures must be the same as in
# ResourceClass.android.kt. A signature that is different matches nothing, and then each read of such a
# type fails with a NoSuchMethodException, but only in a minified build. ConstructorFactoryTest compares
# the two sides.
-keepclassmembers class * extends com.erfangholami.androidsolidservices.shared.model.resource.RDFResource {
    <init>(java.lang.String, java.lang.String, java.util.List, com.erfangholami.androidsolidservices.shared.http.SolidHeaders);
}
-keepclassmembers class * extends com.erfangholami.androidsolidservices.shared.model.resource.NonRDFResource {
    <init>(java.lang.String, java.lang.String, java.io.InputStream);
    <init>(java.lang.String, java.lang.String, com.erfangholami.androidsolidservices.shared.http.SolidHeaders, java.io.InputStream);
    <init>(java.lang.String, java.lang.String, java.io.InputStream, com.erfangholami.androidsolidservices.shared.http.SolidHeaders);
}
