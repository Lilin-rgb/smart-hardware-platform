package com.hardware.platform.service.anomaly;

import com.hardware.platform.entity.Telemetry;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * 纯 Java 轻量二维孤立森林（Isolation Forest）异常检测器。
 * <p>
 * 算法依据 Liu, Ting &amp; Zhou (2008)：
 * - 特征维度：二维 (temperature, humidity)，无需引入 Python 服务或第三方机器学习依赖；
 * - 每次评估将新样本点与最近 N 条历史样本合并建树（每棵隔离树随机选择特征维度并在节点区间内随机切分），
 *   孤立点（离群点）通常在极浅深度即被切分隔离，平均路径长度 E(h(x)) 显著短于正常点；
 * - 异常分数 s(x, ψ) = 2^(-E(h(x)) / c(ψ)) ∈ (0, 1]，分数越接近 1 越异常；
 *   达到 scoreThreshold（默认 0.65）即判定为异常。
 */
@Component
public class IsolationForestDetector {

    private static final int MINIMUM_HISTORY = 4;
    private static final int MINIMUM_TREES = 10;
    private static final long TREE_SEED_STRIDE = 31L;
    private static final double EULER_MASCHERONI = 0.5772156649;
    private static final double SPLIT_EPSILON = 1e-9;

    public IsolationForestResult detect(List<Telemetry> history,
                                        BigDecimal currentTemp,
                                        BigDecimal currentHum,
                                        int minSamples,
                                        int numTrees,
                                        int subSampleSize,
                                        double scoreThreshold,
                                        long randomSeed) {
        int effectiveMin = Math.max(MINIMUM_HISTORY, minSamples);
        if (history == null || currentTemp == null || currentHum == null) {
            return IsolationForestResult.insufficient(0, effectiveMin,
                    "孤立森林输入数据不完整，跳过判定");
        }

        List<double[]> historyPoints = new ArrayList<>(history.size());
        for (Telemetry item : history) {
            if (item != null && item.getTemperature() != null && item.getHumidity() != null) {
                historyPoints.add(new double[]{
                        item.getTemperature().doubleValue(),
                        item.getHumidity().doubleValue()
                });
            }
        }

        if (historyPoints.size() < effectiveMin) {
            String msg = String.format(Locale.ROOT,
                    "孤立森林样本不足（当前 %d 条，至少需要 %d 条历史遥测，暂不判定）",
                    historyPoints.size(), effectiveMin);
            return IsolationForestResult.insufficient(historyPoints.size(), effectiveMin, msg);
        }

        double[] target = new double[]{currentTemp.doubleValue(), currentHum.doubleValue()};
        return detectPoints(historyPoints, target, numTrees, subSampleSize, scoreThreshold, randomSeed);
    }

    /**
     * 基于二维浮点特征点执行孤立森林检测（便于算法层直接单元测试）。
     */
    public IsolationForestResult detectPoints(List<double[]> historyPoints,
                                              double[] target,
                                              int numTrees,
                                              int subSampleSize,
                                              double scoreThreshold,
                                              long randomSeed) {
        int trees = Math.max(MINIMUM_TREES, numTrees);
        int totalPoints = historyPoints.size() + 1;
        int psi = Math.max(2, Math.min(subSampleSize, totalPoints));
        int maxDepth = Math.max(1, (int) Math.ceil(Math.log(psi) / Math.log(2.0)));

        double totalPathLength = 0.0;
        for (int t = 0; t < trees; t++) {
            Random rng = new Random(randomSeed + TREE_SEED_STRIDE * t);
            List<double[]> sample = drawSubSample(historyPoints, target, psi, rng);
            IsolationNode root = buildTree(sample, 0, maxDepth, rng);
            totalPathLength += pathLength(target, root, 0);
        }

        double avgPathLength = totalPathLength / trees;
        double cPsi = averagePathLength(psi);
        double score = cPsi <= 0.0 ? 0.0 : Math.pow(2.0, -avgPathLength / cPsi);
        score = Math.max(0.0, Math.min(1.0, score));
        boolean anomalous = score >= scoreThreshold;

        String summary;
        if (anomalous) {
            summary = String.format(Locale.ROOT,
                    "孤立森林二维检出：温度 %.2f℃、湿度 %.2f%% 孤立分数 %.4f >= 阈值 %.2f（树数=%d, 样本=%d）",
                    target[0], target[1], score, scoreThreshold, trees, psi);
        } else {
            summary = String.format(Locale.ROOT,
                    "孤立森林判定正常：孤立分数 %.4f < 阈值 %.2f（树数=%d, 样本=%d）",
                    score, scoreThreshold, trees, psi);
        }

        return new IsolationForestResult(true, anomalous, score, avgPathLength, trees, psi, summary);
    }

    private List<double[]> drawSubSample(List<double[]> historyPoints,
                                         double[] target,
                                         int psi,
                                         Random rng) {
        int total = historyPoints.size() + 1;
        if (psi >= total) {
            List<double[]> all = new ArrayList<>(total);
            all.addAll(historyPoints);
            all.add(target);
            return all;
        }

        // 部分 Fisher-Yates 无放回抽样（psi - 1 个历史点 + 当前待评估点）
        int neededHistory = psi - 1;
        int n = historyPoints.size();
        int[] indices = new int[n];
        for (int i = 0; i < n; i++) {
            indices[i] = i;
        }
        List<double[]> sample = new ArrayList<>(psi);
        for (int i = 0; i < neededHistory; i++) {
            int j = i + rng.nextInt(n - i);
            int tmp = indices[i];
            indices[i] = indices[j];
            indices[j] = tmp;
            sample.add(historyPoints.get(indices[i]));
        }
        sample.add(target);
        return sample;
    }

    private IsolationNode buildTree(List<double[]> points, int depth, int maxDepth, Random rng) {
        int size = points.size();
        if (depth >= maxDepth || size <= 1) {
            return IsolationNode.external(size);
        }

        double min0 = Double.POSITIVE_INFINITY;
        double max0 = Double.NEGATIVE_INFINITY;
        double min1 = Double.POSITIVE_INFINITY;
        double max1 = Double.NEGATIVE_INFINITY;

        for (double[] p : points) {
            if (p[0] < min0) min0 = p[0];
            if (p[0] > max0) max0 = p[0];
            if (p[1] < min1) min1 = p[1];
            if (p[1] > max1) max1 = p[1];
        }

        boolean spread0 = (max0 - min0) > SPLIT_EPSILON;
        boolean spread1 = (max1 - min1) > SPLIT_EPSILON;
        if (!spread0 && !spread1) {
            return IsolationNode.external(size);
        }

        int splitAttr;
        if (spread0 && spread1) {
            splitAttr = rng.nextBoolean() ? 0 : 1;
        } else {
            splitAttr = spread0 ? 0 : 1;
        }

        double minVal = splitAttr == 0 ? min0 : min1;
        double maxVal = splitAttr == 0 ? max0 : max1;
        double splitValue = minVal + rng.nextDouble() * (maxVal - minVal);

        List<double[]> left = new ArrayList<>(size / 2 + 1);
        List<double[]> right = new ArrayList<>(size / 2 + 1);
        for (double[] p : points) {
            if (p[splitAttr] < splitValue) {
                left.add(p);
            } else {
                right.add(p);
            }
        }

        if (left.isEmpty() || right.isEmpty()) {
            return IsolationNode.external(size);
        }

        return IsolationNode.internal(
                splitAttr,
                splitValue,
                buildTree(left, depth + 1, maxDepth, rng),
                buildTree(right, depth + 1, maxDepth, rng)
        );
    }

    private double pathLength(double[] point, IsolationNode node, int currentDepth) {
        if (node.external) {
            return currentDepth + averagePathLength(node.size);
        }
        if (point[node.splitAttr] < node.splitValue) {
            return pathLength(point, node.left, currentDepth + 1);
        }
        return pathLength(point, node.right, currentDepth + 1);
    }

    /**
     * 二叉搜索树不成功查找的平均路径长度修正因子 c(n)。
     */
    static double averagePathLength(int n) {
        if (n <= 1) {
            return 0.0;
        }
        if (n == 2) {
            return 1.0;
        }
        double harmonic = Math.log(n - 1.0) + EULER_MASCHERONI;
        return 2.0 * harmonic - (2.0 * (n - 1.0) / n);
    }

    private static final class IsolationNode {
        final boolean external;
        final int size;
        final int splitAttr;
        final double splitValue;
        final IsolationNode left;
        final IsolationNode right;

        private IsolationNode(boolean external, int size, int splitAttr, double splitValue,
                              IsolationNode left, IsolationNode right) {
            this.external = external;
            this.size = size;
            this.splitAttr = splitAttr;
            this.splitValue = splitValue;
            this.left = left;
            this.right = right;
        }

        static IsolationNode external(int size) {
            return new IsolationNode(true, size, -1, 0.0, null, null);
        }

        static IsolationNode internal(int splitAttr, double splitValue,
                                      IsolationNode left, IsolationNode right) {
            return new IsolationNode(false, 0, splitAttr, splitValue, left, right);
        }
    }

    public static final class IsolationForestResult {
        private final boolean sufficientSamples;
        private final boolean anomalous;
        private final double score;
        private final double avgPathLength;
        private final int numTrees;
        private final int sampleSize;
        private final String summary;

        public IsolationForestResult(boolean sufficientSamples,
                                     boolean anomalous,
                                     double score,
                                     double avgPathLength,
                                     int numTrees,
                                     int sampleSize,
                                     String summary) {
            this.sufficientSamples = sufficientSamples;
            this.anomalous = anomalous;
            this.score = score;
            this.avgPathLength = avgPathLength;
            this.numTrees = numTrees;
            this.sampleSize = sampleSize;
            this.summary = summary;
        }

        public static IsolationForestResult insufficient(int actualSamples, int requiredSamples, String summary) {
            return new IsolationForestResult(false, false, 0.0, 0.0, 0, actualSamples, summary);
        }

        public boolean isSufficientSamples() {
            return sufficientSamples;
        }

        public boolean isAnomalous() {
            return anomalous;
        }

        public double getScore() {
            return score;
        }

        public double getAvgPathLength() {
            return avgPathLength;
        }

        public int getNumTrees() {
            return numTrees;
        }

        public int getSampleSize() {
            return sampleSize;
        }

        public String getSummary() {
            return summary;
        }
    }
}
