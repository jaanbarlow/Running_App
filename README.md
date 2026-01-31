# RunningWithAndroid

Android GPS Application 

UI is NOTTTTTTTTT in app/src/main/res/layout/activity_main.xml

Its in MainActivity.kt LocationScreen function

app/src/main/java/.../MainActivity.kt
    -Request location permissions
    -Access the GPS (via FusedLocationProviderClient)
    -Update the UI with coordinates
    -(Later) record running paths, speed, etc.


app/src/main/AndroidManifest.xml
    -This defines your app’s permissions and core settings.
    -You need to add GPS permissions here


app/build.gradle
    -This file manages dependencies (libraries you use).
    -Add the Google Play Services Location dependency here for GPS
jaan