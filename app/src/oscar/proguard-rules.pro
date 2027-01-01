# Made by name while the app runs. The library's own rule only keeps the class, and R8 then removes the constructor that
# nothing seems to use.
-keep class * extends androidx.room.RoomDatabase { void <init>(); }
