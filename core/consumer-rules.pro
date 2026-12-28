# Solid Services — the R8 rules for an app that uses the library.
# Gradle packs this file into the AAR of `core`, and R8 reads it when an app makes its release build. The
# library itself is not minified, and no other module needs a rule.

# The names of the models.
#
# The models are Parcelable, and they cross the border between two processes. The default rules of the
# Android Gradle Plugin keep the CREATOR field of each Parcelable, thus this file has no rule for it. They do
# not keep the NAME of the class, and the name is necessary:
#  - Parcel.writeParcelable writes the name of the class for the reader. A nested model uses it.
#  - A Bundle does the same for each answer of the host (IpcEnvelope).
# The process that writes decides the name. A minified host wrote "xt5" for a class that the other app knows
# by its full name, thus the other app got a BadParcelableException. This occurred only in release builds.
#
# The rule is for the full package of the library and not only for the models: a class that has no rule fails
# only in a minified build, and one name more costs almost nothing. With -keepnames, R8 can still remove a
# class that nobody uses.
-keepnames class com.erfangholami.solidservices.** implements android.os.Parcelable

# The constructors of the resource types of an app.
#
# An app can read a document as a resource type of its own. SolidResourceTypes makes such a type:
#  - A type of the library, and a type that the app registers, has a direct reference to its constructor. It
#    needs no rule.
#  - For each other type, SolidResourceTypes calls Class.getConstructor(...).newInstance(...). R8 does not
#    see this call, thus these rules keep the constructor.
# `extends` covers the types of an app, in each package. The signatures must be the same as in
# ResourceClass.android.kt. A signature that is different matches nothing, and then each read of such a type
# fails with a NoSuchMethodException, but only in a minified build. ConstructorFactoryTest compares the two
# sides.
-keepclassmembers class * extends com.erfangholami.solidservices.core.resource.RDFResource {
    <init>(java.lang.String, java.lang.String, java.util.List, com.erfangholami.solidservices.core.http.SolidHeaders);
}
-keepclassmembers class * extends com.erfangholami.solidservices.core.resource.NonRDFResource {
    <init>(java.lang.String, java.lang.String, java.io.InputStream);
    <init>(java.lang.String, java.lang.String, com.erfangholami.solidservices.core.http.SolidHeaders, java.io.InputStream);
    <init>(java.lang.String, java.lang.String, java.io.InputStream, com.erfangholami.solidservices.core.http.SolidHeaders);
}
