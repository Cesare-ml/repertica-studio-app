package com.repertica.studio;

import static org.junit.Assert.*;
import android.net.Uri;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.lang.reflect.Method;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class ServiceOriginTest {
    @Test public void acceptsOnlyConfiguredHttpsHostAndPort() throws Exception {
        Method isService = MainActivity.class.getDeclaredMethod("isService", Uri.class); isService.setAccessible(true);
        Method isBlob = MainActivity.class.getDeclaredMethod("isFirstPartyBlob", Uri.class); isBlob.setAccessible(true);
        String origin = BuildConfig.STUDIO_ORIGIN;
        assertEquals(true, isService.invoke(null, Uri.parse(origin + "/app")));
        assertEquals(true, isBlob.invoke(null, Uri.parse("blob:" + origin + "/fixture")));
        assertEquals(false, isService.invoke(null, Uri.parse(origin.replace("https://", "http://") + "/app")));
        assertEquals(false, isService.invoke(null, Uri.parse("https://studio.repertica.com.evil.example/app")));
        assertEquals(false, isService.invoke(null, Uri.parse("https://studio.repertica.com@evil.example/app")));
        assertEquals(false, isBlob.invoke(null, Uri.parse("blob:https://evil.example/fixture")));
        assertEquals(false, isService.invoke(null, Uri.parse("https://127.0.0.1:14101/app")));
        assertEquals(false, isService.invoke(null, Uri.parse(BuildConfig.STUDIO_STAGING ? "https://studio.repertica.com/app" : "https://127.0.0.1:14100/app")));
    }
}
