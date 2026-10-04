package com.qiushui1012.mod.remotewhitelist.util;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

/**
 * {@code JsonParser} 解析入口的 pattern 定义。
 *
 * <p>静态方法 {@code JsonParser.parseString} 是 gson 2.8.6 才加入的，而 1.14.4–1.17.1
 * 携带的是 gson 2.8.0；在这些版本上只能用实例方法（其解析为宽松模式）。解析失败时
 * 两者都抛出 {@code JsonParseException}，调用方应按该类型捕获。</p>
 *
 * <p>{@link #parse(String)} 带 {@link Pattern}，是预处理器的 pattern 定义：源码里直接写
 * {@code JsonParser.parseString(text)}，为旧版本预处理时会被替换成
 * {@code new JsonParser().parse(text)}。保留为 public 是给整文件覆盖的
 * {@code versions/} 源码用的，那些文件直接调用它。</p>
 */
public final class Jsons {

    private Jsons() {
    }

    /**
     * pattern 定义。
     *
     * @throws com.google.gson.JsonParseException 文本不是合法 JSON 时
     */
    @Pattern
    public static JsonElement parse(String text) {
        //#if MC >= 11802
        return JsonParser.parseString(text);
        //#else
        //$$ return new JsonParser().parse(text);
        //#endif
    }
}
