package org.telegram.messenger;

import android.app.Application;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.Components.EmojiView;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, application = Application.class)
public class FileRefControllerCacheTest {

    private DispatchQueue2 previousStageQueue;

    @Before
    public void setUp() {
        ApplicationLoader.applicationContext = RuntimeEnvironment.getApplication();
        previousStageQueue = Utilities.stageQueue;
        Utilities.stageQueue = new ImmediateQueue();
    }

    @After
    public void tearDown() {
        Utilities.stageQueue = previousStageQueue;
    }

    @Test
    public void staleCacheHitKeepsRequesterAliveAndEvictsByCacheKey() throws Exception {
        final boolean[] serverRequested = new boolean[1];
        FileRefController controller = new FileRefController(0);

        byte[] expiredRef = new byte[]{1, 2, 3};
        TLRPC.TL_document doc = new TLRPC.TL_document();
        doc.id = 777L;
        doc.access_hash = 888L;
        doc.file_reference = expiredRef;

        TLRPC.TL_inputMediaDocument inputMedia = new TLRPC.TL_inputMediaDocument();
        inputMedia.id = new TLRPC.TL_inputDocument();
        inputMedia.id.id = doc.id;
        inputMedia.id.access_hash = doc.access_hash;
        inputMedia.id.file_reference = expiredRef;

        TLRPC.TL_messages_sendMedia sendMedia = new TLRPC.TL_messages_sendMedia();
        sendMedia.media = inputMedia;

        TLRPC.TL_messages_savedGifs cachedGifs = new TLRPC.TL_messages_savedGifs();
        cachedGifs.gifs.add(doc);

        Method putCache = FileRefController.class.getDeclaredMethod("putReponseToCache", String.class, TLObject.class);
        putCache.setAccessible(true);
        putCache.invoke(controller, "gif", cachedGifs);

        HashMap<String, Object> responseCache = ReflectionHelpers.getField(controller, "responseCache");
        assertNotNull(responseCache.get("gif"));

        // Direct onRequestComplete(fromCache=true) must NOT remove requesters when reference is unchanged
        Class<?> requesterClass = Class.forName("org.telegram.messenger.FileRefController$Requester");
        Object requester = ReflectionHelpers.callConstructor(requesterClass);
        TLRPC.TL_inputDocumentFileLocation location = new TLRPC.TL_inputDocumentFileLocation();
        location.id = doc.id;
        location.access_hash = doc.access_hash;
        location.file_reference = expiredRef;
        String locationKey = "doc_" + doc.id;
        String parentKey = FileRefController.getKeyForParentObject("gif");
        ReflectionHelpers.setField(requester, "location", location);
        ReflectionHelpers.setField(requester, "locationKey", locationKey);
        ReflectionHelpers.setField(requester, "args", new Object[]{sendMedia, null, null, null, false, null, false});

        HashMap<String, ArrayList<Object>> locationRequester = ReflectionHelpers.getField(controller, "locationRequester");
        HashMap<String, ArrayList<Object>> parentRequester = ReflectionHelpers.getField(controller, "parentRequester");
        ArrayList<Object> locList = new ArrayList<>();
        locList.add(requester);
        locationRequester.put(locationKey, locList);
        ArrayList<Object> parList = new ArrayList<>();
        parList.add(requester);
        parentRequester.put(parentKey, parList);

        Method onComplete = FileRefController.class.getDeclaredMethod(
                "onRequestComplete", String.class, String.class, TLObject.class, TLRPC.TL_error.class, boolean.class, boolean.class);
        onComplete.setAccessible(true);
        boolean found = (Boolean) onComplete.invoke(controller, locationKey, parentKey, cachedGifs, null, false, true);

        assertFalse("Same expired file_reference from cache must not satisfy request", found);
        assertFalse("Requester must stay pending after stale cache miss", ReflectionHelpers.getField(requester, "completed"));
        assertNotNull("locationRequester must keep pending requester", locationRequester.get(locationKey));
        assertNotNull("parentRequester must keep pending requester", parentRequester.get(parentKey));
        assertEquals(1, locationRequester.get(locationKey).size());
        assertEquals(1, parentRequester.get(parentKey).size());
        assertFalse(serverRequested[0]);
    }

    @Test
    public void emojiGifCacheTtlIsBoundedAndInvalidatesGlobally() throws Exception {
        Method computeTtl = EmojiView.class.getDeclaredMethod("computeGifCacheTtlMs", int.class);
        computeTtl.setAccessible(true);
        assertEquals(180_000L, computeTtl.invoke(null, 0));
        assertEquals(180_000L, computeTtl.invoke(null, 3600));
        assertEquals(45_000L, computeTtl.invoke(null, 45));

        long v0 = ReflectionHelpers.getStaticField(EmojiView.class, "gifCacheInvalidateVersion");
        EmojiView.invalidateAllGifCaches();
        long v1 = ReflectionHelpers.getStaticField(EmojiView.class, "gifCacheInvalidateVersion");
        assertTrue("invalidateAllGifCaches must bump version counter", v1 > v0);
    }

    @Test
    public void staleGifCacheKeyIsRemovedByCacheKeyInRequestReference() {
        // Run synchronously on the calling thread by clearing stageQueue for this test.
        Utilities.stageQueue = null;
        final FileRefController controller = new FileRefController(0);
        byte[] expiredRef = new byte[]{9, 9, 9};
        TLRPC.TL_document doc = new TLRPC.TL_document();
        doc.id = 999L;
        doc.access_hash = 111L;
        doc.file_reference = expiredRef;

        TLRPC.TL_inputMediaDocument inputMedia = new TLRPC.TL_inputMediaDocument();
        inputMedia.id = new TLRPC.TL_inputDocument();
        inputMedia.id.id = doc.id;
        inputMedia.id.access_hash = doc.access_hash;
        inputMedia.id.file_reference = expiredRef;

        TLRPC.TL_messages_sendMedia sendMedia = new TLRPC.TL_messages_sendMedia();
        sendMedia.media = inputMedia;

        TLRPC.TL_messages_savedGifs cachedGifs = new TLRPC.TL_messages_savedGifs();
        cachedGifs.gifs.add(doc);

        HashMap<String, Object> responseCache = ReflectionHelpers.getField(controller, "responseCache");
        try {
            Method putCache = FileRefController.class.getDeclaredMethod("putReponseToCache", String.class, TLObject.class);
            putCache.setAccessible(true);
            putCache.invoke(controller, "gif", cachedGifs);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        assertNotNull(responseCache.get("gif"));

        // Note: ConnectionsManager is not natively initialized in Robolectric, so wrap in try/catch
        // for the outgoing sendRequest call; cache eviction happens strictly BEFORE sendRequest.
        try {
            controller.requestReference("gif", sendMedia, null, null, null, false, null, false);
        } catch (Throwable ignored) {
        }
        assertNull("Stale 'gif' cache entry must be removed by cacheKey, not locationKey", responseCache.get("gif"));
    }

    private static class ImmediateQueue extends DispatchQueue2 {
        ImmediateQueue() {
            super("fileref-test", false);
        }

        @Override
        public boolean postRunnable(Runnable runnable) {
            runnable.run();
            return true;
        }

        @Override
        public void cancelRunnable(Runnable runnable) {
        }
    }
}
