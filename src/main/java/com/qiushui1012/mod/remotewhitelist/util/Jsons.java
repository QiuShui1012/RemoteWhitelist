package com.qiushui1012.mod.remotewhitelist.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

/**
 * 为平台专用源码提供统一的 JSON 解析入口。
 * 预处理器也会将共享源码中的静态调用替换为旧版 Gson 支持的实例方法。
 */
public final class Jsons {

    private Jsons() {
    }

    /**
     * 解析 JSON 文本。
     *
     * @param text 合法 JSON 文本
     * @return 解析后的 JSON 元素
     * @throws com.google.gson.JsonParseException 文本不是合法 JSON 时
     */
    @Pattern
    public static JsonElement parse(String text) {
        //#if MC >= 1_18_02
        return JsonParser.parseString(text);
        //#else
        //$$ return new JsonParser().parse(text);
        //#endif
    }
}
