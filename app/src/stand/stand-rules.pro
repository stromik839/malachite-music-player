# The stand opens screens by their names.
-keep class app.malachite.player.ui.Screen$* { public static ** INSTANCE; }
-keepnames class app.malachite.player.ui.Screen$*
-keepattributes InnerClasses,EnclosingMethod
