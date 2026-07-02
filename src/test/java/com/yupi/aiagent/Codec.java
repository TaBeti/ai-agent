package com.yupi.aiagent;

import java.util.ArrayList;
import java.util.List;

public class Codec {
    //在每一个字符串前面加上它的长度和一个分隔符/
    public String encode(List<String> strs) {
        StringBuilder sb = new StringBuilder();
        for (String s : strs) {
            sb.append(s.length()).append("/").append(s);
        }
        return sb.toString();
    }

    public List<String> decode(String s) {
        List<String> res = new ArrayList<>();
        int i = 0;
        while (i < s.length()) {
            //1.找到分隔符/的位置
            int index = s.indexOf("/", i);
            //2.截取/之前的数字，也就是字符串的长度
            int size = Integer.parseInt(s.substring(i, index));
            //3.移动i到内容开始的位置
            i = index + 1;
            //4.根据长度截取具体内容
            String content = s.substring(i, i + size);
            res.add(content);
            //5.将i移动到下一个块的起始位置
            i += size;
        }
        return res;
    }

    public static void main(String[] args) {
        Codec codec = new Codec();
        List<String> strs = new ArrayList<>();
        strs.add("hello");
        strs.add("world");
        String encode = codec.encode(strs);
        System.out.println(encode);
        List<String> decode = codec.decode(encode);
        System.out.println(decode);

        Thread thread1 = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(1000);
                    System.out.println("hello world");
                } catch (InterruptedException e) {
                    e.printStackTrace();
                }
            }
        });
        thread1.start();
    }
}
