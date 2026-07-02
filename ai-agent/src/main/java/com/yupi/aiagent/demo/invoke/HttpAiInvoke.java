package com.yupi.aiagent.demo.invoke;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;

/**
 * 阿里云灵积 AI HTTP调用
 */
public class HttpAiInvoke {
    public static void main(String[] args) {
        // 准备请求URL
        String url = "https://dashscope.aliyuncs.com/api/v1/services/aigc/text-generation/generation";

        // 构建请求体数据
        JSONObject requestBody = JSONUtil.createObj()
                .set("model", "qwen-plus")
                .set("input", JSONUtil.createObj().set("messages", new JSONObject[]{
                        JSONUtil.createObj().set("role", "system").set("content", "You are a helpful assistant."),
                        JSONUtil.createObj().set("role", "user").set("content", "你是谁？")
                }))
                .set("parameters", JSONUtil.createObj().set("result_format", "message"));

        // 发送POST请求
        HttpResponse response = HttpRequest.post(url)
                .header("Authorization", "Bearer " + TestApiKey.API_KEY)
                .header("Content-Type", "application/json")
                .body(requestBody.toString())
                .execute();

        // 输出响应结果
        System.out.println(response.body());
    }
}
