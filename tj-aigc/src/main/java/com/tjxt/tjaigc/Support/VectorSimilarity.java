package com.tjxt.tjaigc.Support;

import java.util.List;

/**
 * 计算向量余弦相似度，用于筛选相关资料。
 */
public final class VectorSimilarity {
    private VectorSimilarity() {}

    /**
     * 计算两个向量的余弦相似度。
     *
     * @param left 第一个向量的各维分量
     * @param right 第二个向量的各维分量
     * @return 余弦相似度，维数不同或任一向量的长度为零时返回 {@code 0}
     */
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
