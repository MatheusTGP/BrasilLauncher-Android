# Add project specific ProGuard rules here.
# By default, the flags in this file are appended to flags specified
# in C:\tools\adt-bundle-windows-x86_64-20131030\sdk/tools/proguard/proguard-android.txt
# You can edit the include path and order by changing the proguardFiles
# directive in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Add any project specific keep options here:

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# We use Reflection on the builder to avoid creating too many objects
 -keep class net.objecthunter.exp4j.ExpressionBuilder**
 -keepclassmembers class net.objecthunter.exp4j.ExpressionBuilder** {
    *;
 }

# Sala online (LAN): o Terracotta chama estes métodos pelo nome, de dentro da biblioteca nativa
-keep class com.matheustgp.brasillauncher.lan.TerracottaAndroidAPI { *; }


# ---------------------------------------------------------------------------------------------------------------
# R8 do BrasilLauncher: reduz o app e OFUSCA o código próprio (com.matheustgp.brasillauncher: classes e métodos).
# Não ofusca o java.awt embutido (viraria a.a), o JNI, o SDL nem as bibliotecas que acham coisas pelo nome (Gson, EventBus);
# os campos do launcher mantêm o nome porque o Gson os lê pelo nome. Não otimiza (-dontoptimize).
# ---------------------------------------------------------------------------------------------------------------
-dontoptimize

# Biblioteca nativa: métodos native e callbacks chamados pelo C (CallbackBridge, JREUtils, SDLActivity, LWJGL...)
-keepclasseswithmembers class * { native <methods>; }
-keep class org.lwjgl.** { *; }
-keep class org.libsdl.app.** { *; }
-keep class net.kdt.pojavlaunch.** { *; }
-keep class org.jackhuang.hmcl.** { *; }

# O java.awt, o javax e o dalvik embutidos são os do jogo: precisam existir exatamente como estão
-keep class java.** { *; }
-keep class javax.** { *; }
-keep class sun.** { *; }
-keep class dalvik.** { *; }

# O próprio launcher: Gson (modelos lidos pelo nome do campo), EventBus (@Subscribe), Activities/serviços e chamadas do JNI
-keep class com.matheustgp.brasillauncher.lan.TerracottaAndroidAPI { *; }
# Ofusca classes e métodos do launcher, mas os campos (modelos do Gson), os enums e quem implementa Parcelable/Serializable ficam
-keepclassmembers class com.matheustgp.brasillauncher.** { <fields>; }
-keepclassmembers enum com.matheustgp.brasillauncher.** { *; }
-keepclassmembers class com.matheustgp.brasillauncher.** implements java.io.Serializable { *; }
-keepclassmembers class com.matheustgp.brasillauncher.** implements android.os.Parcelable { *; }
-renamesourcefileattribute SourceFile
-keepattributes SourceFile,LineNumberTable
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keepclassmembers class * { @org.greenrobot.eventbus.Subscribe <methods>; }

# Bibliotecas que usam reflexão
-keep class com.google.gson.** { *; }
-keep class com.moandjiezana.toml.** { *; }
-keep class org.apache.commons.** { *; }
-keep class org.tukaani.xz.** { *; }
-keep class net.sourceforge.htmlcleaner.** { *; }
-keep class org.commonmark.** { *; }
-keep class top.fifthlight.touchcontroller.** { *; }
-keep class com.bytedance.** { *; }
-keep class com.github.megatronking.stringfog.** { *; }

# Classes citadas por outras e ausentes no Android (o R8 reclama, mas nada as usa em tempo de execução)
-dontwarn java.awt.**
-dontwarn javax.**
-dontwarn sun.**
-dontwarn org.apache.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
# slf4j 1.x procura o StaticLoggerBinder e, sem ele, usa o logger que não faz nada
-dontwarn org.slf4j.impl.**
