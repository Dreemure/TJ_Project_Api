package com.tjxt.tjaigc.Support;

import java.util.List;

/**
 * 计算向量余弦相似度，用于筛选相关资料。
 */
public final class VectorSimilarity {
    private VectorSimilarity() {}

    public static double cosine(List<Double> left, List<Double> right) {
        if (left.size() != right.size()) {
            return 0;
        }
        double dot = 0;
        double leftLength = 0;
        double rightLength = 0;
        for (int i = 0; i < left.size(); i++) {
            dot += left.get(i) * right.get(i);
            leftLength += left.get(i) * left.get(i);
            rightLength += right.get(i) * right.get(i);
        }
        if (leftLength == 0 || rightLength == 0) {
            return 0;
        }
        return dot / Math.sqrt(leftLength * rightLength);
    }
}
