package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.qiushui1012.mod.remotewhitelist.util.Jsons;
import org.junit.Assert;
import org.junit.Test;

/** 验证两种客户端共用的订阅协议和刷新条件。 */
public class WsReloaderTest {

    @Test
    public void subscribesInOrderAndMatchesOnlyRequestedEvents() {
        AtomicInteger reloads = new AtomicInteger();
        List<String> sent = new ArrayList<>();
        WsReloader.Settings settings = new WsReloader.Settings(
            "ws://localhost", "", Arrays.asList("foo", "bar", "foo"), true, true);
        WsReloader client = WsReloader.create(settings, reloads::incrementAndGet);
        try {
            client.onConnected(sent::add);
            client.onConnected(sent::add);
            Assert.assertEquals(2, sent.size());
            Assert.assertEquals(Jsons.parse("{\"type\":\"subscribe\",\"events\":[\"foo\",\"bar\"]}"), Jsons.parse(sent.get(0)));
            Assert.assertEquals(sent.get(0), sent.get(1));
            client.handleMessage("{\"type\":\"event\",\"event\":\"example\"}");
            client.handleMessage("{\"type\":\"example\",\"event\":\"foo\"}");
            Assert.assertEquals(0, reloads.get());
            client.handleMessage("{\"type\":\"event\",\"event\":\"foo\"}");
            client.handleMessage("{\"type\":\"bar\"}");
            client.handleMessage("{\"event\":\"foo\"}");
            client.handleMessage(" bar ");
            Assert.assertEquals(4, reloads.get());
        } finally {
            client.close();
        }
    }

    @Test
    public void receivesPushEventsWithoutSubscription() {
        AtomicInteger reloads = new AtomicInteger();
        List<String> sent = new ArrayList<>();
        WsReloader.Settings settings = new WsReloader.Settings(
            "ws://localhost", "", Collections.emptyList(), false, true);
        WsReloader client = WsReloader.create(settings, reloads::incrementAndGet);
        try {
            client.onConnected(sent::add);
            Assert.assertTrue(sent.isEmpty());
            client.handleMessage("whitelist.changed");
            Assert.assertEquals(1, reloads.get());
        } finally {
            client.close();
        }
    }

    @Test
    public void ignoresControlMessagesAndLateEvents() {
        AtomicInteger reloads = new AtomicInteger();
        WsReloader.Settings settings = new WsReloader.Settings(
            "ws://localhost", "", Collections.emptyList(), true, false);
        WsReloader client = WsReloader.create(settings, reloads::incrementAndGet);
        List<String> sent = new ArrayList<>();
        try {
            client.onConnected(sent::add);
            Assert.assertEquals(Jsons.parse("{\"type\":\"subscribe\"}"), Jsons.parse(sent.get(0)));
            client.handleMessage("{\"type\":\"subscribed\"}");
            client.handleMessage("{\"type\":\"pong\"}");
            client.handleMessage("{\"type\":\"error\",\"error\":\"example\"}");
            Assert.assertEquals(0, reloads.get());
            client.handleMessage("{\"type\":\"event\",\"event\":\"whitelist.changed\"}");
            Assert.assertEquals(1, reloads.get());
        } finally {
            client.close();
        }
        client.onConnected(sent::add);
        client.handleMessage("whitelist.changed");
        Assert.assertEquals(1, sent.size());
        Assert.assertEquals(1, reloads.get());
    }
}
