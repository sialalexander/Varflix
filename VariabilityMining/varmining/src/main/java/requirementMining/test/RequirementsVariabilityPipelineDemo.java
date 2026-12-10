package requirementMining.test;

import requirementMining.FeatureModelGenerator;
import requirementMining.HACClusterer;
import requirementMining.HACClusterer.ThresholdCriterion;
import requirementMining.RequirementPreprocessor;
import requirementMining.RequirementsVariabilityExtractor;
import requirementMining.SimilarityNetworkCalculator;
import requirementMining.helper.ClusterNode;
import requirementMining.helper.NLPResult;
import requirementMining.helper.SimilarityResult;
import variabilityMining.Language;
import varflixModel.IVariabilityGroup;
import varflixModel.requirements.RequirementVariability;
import varflixModel.requirements.RequirementVariabilityGroup;
import varflixModel.requirements.RequirementVariant;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.*;
import java.util.stream.Stream;

/**
 * Description: End-to-end presentation runner demonstrating every stage of the requirement variability
 * mining pipeline (Ingestion & Deduplication -> NLP Preprocessing -> Similarity Matrix -> HAC Clustering -> Feature Tree).
 */
public class RequirementsVariabilityPipelineDemo {

    private static final String DEMO_DATA_PATH =
            "VariabilityMining/varmining/src/main/java/requirementMining/test/testData/demo";
    private static final Language LANGUAGE = Language.GERMAN;

    public static void main(String[] args) throws IOException {
        printBanner("VARFLIX - REQUIREMENTS VARIABILITY MINING PIPELINE DEMO");

        // =========================================================================
        // STEP 1: VARIANT INGESTION, DEDUPLICATION & TRACEABILITY MAPPING
        // =========================================================================
        printStepHeader(1, "Variant Ingestion & Cross-Variant Deduplication",
                "Reads variant files, merges identical descriptions across different ReqIDs, and resolves ID collisions.");

        Map<String, String> requirementsMap = new LinkedHashMap<>();
        Map<String, Set<String>> reqToVariantsMap = new LinkedHashMap<>();
        Map<String, Map<String, String>> canonicalToVariantIds = new LinkedHashMap<>();
        List<String> ingestionLog = new ArrayList<>();

        int totalRawLines = loadDemoVariants(
                Paths.get(DEMO_DATA_PATH),
                requirementsMap,
                reqToVariantsMap,
                canonicalToVariantIds,
                ingestionLog
        );

        Set<String> allVariants = new LinkedHashSet<>();
        reqToVariantsMap.values().forEach(allVariants::addAll);

        System.out.println("Loaded Variants (" + allVariants.size() + "): " + allVariants);
        System.out.println("Raw Requirement Entries Read: " + totalRawLines
                + " -> Unique Canonical Requirements: " + requirementsMap.size());
        System.out.println("Deduplication & Collision Events:");
        for (String event : ingestionLog) {
            System.out.println("  * " + event);
        }

        // =========================================================================
        // STEP 2: NLP PREPROCESSING (TOKENIZATION, STOPWORDS, POS, LEMMATIZATION)
        // =========================================================================
        printStepHeader(2, "NLP Preprocessing",
                "Tokenizes German requirements, removes stopwords, assigns POS tags, and sanitizes lemmas.");

        Map<String, NLPResult> nlpMap = RequirementPreprocessor.preprocess(requirementsMap, LANGUAGE);

        System.out.println("Preprocessed " + nlpMap.size() + " requirements (showing 2 representative examples):");
        int shownNlp = 0;
        for (Map.Entry<String, NLPResult> entry : nlpMap.entrySet()) {
            if (shownNlp++ >= 2) break;
            String id = entry.getKey();
            NLPResult nlp = entry.getValue();
            System.out.println("  [" + id + "] Raw:    " + requirementsMap.get(id));
            System.out.println("           Tokens: " + Arrays.toString(nlp.tokens));
            System.out.println("           Tags:   " + Arrays.toString(nlp.tags));
            System.out.println("           Lemmas: " + Arrays.toString(nlp.lemmas));
        }

        // =========================================================================
        // STEP 3: SEMANTIC + LEXICAL SIMILARITY NETWORK (BM25+ & WORD EMBEDDINGS)
        // =========================================================================
        printStepHeader(3, "Similarity Network Calculation",
                "Combines syntactic/IDF-weighted BM25+ scores with FastText word embedding cosine similarity.");

        List<String> orderedReqIds = new ArrayList<>(requirementsMap.keySet());
        List<NLPResult> orderedNlpResults = orderedReqIds.stream()
                .map(nlpMap::get)
                .toList();

        SimilarityResult similarityResult = SimilarityNetworkCalculator.processRequirements(orderedNlpResults, LANGUAGE);
        double[][] matrix = similarityResult.similarityMatrix;

        System.out.println("Computed Similarity Matrix: " + matrix.length + "x" + matrix.length);
        printMatrixSnippet(matrix, orderedReqIds, 5);
        printSamplePairSimilarity(matrix, orderedReqIds, "REQ-10", "REQ-13", "High similarity (Mechanical vs. Electronic Gear Display)");
        printSamplePairSimilarity(matrix, orderedReqIds, "REQ-01", "REQ-50", "Low similarity  (Auto Lighting vs. Reverse Assist)");

        // =========================================================================
        // STEP 4: HIERARCHICAL AGGLOMERATIVE CLUSTERING (HAC)
        // =========================================================================
        printStepHeader(4, "Hierarchical Agglomerative Clustering (HAC)",
                "Groups semantically related requirements using automatic Silhouette threshold selection.");

        HACClusterer clusterer = new HACClusterer();
        List<ClusterNode> rawClusters = clusterer.cluster(matrix, orderedReqIds, ThresholdCriterion.SILHOUETTE);

        System.out.println("Optimal Cut-Off (SILHOUETTE) produced " + rawClusters.size() + " semantic clusters:");
        for (ClusterNode cluster : rawClusters) {
            System.out.println("  * Cluster #" + cluster.getClusterId() + " -> Reqs: " + cluster.getRequirementIds());
        }

        // =========================================================================
        // STEP 5: FEATURE MODEL GENERATION, CLUSTER SPLITTING & VARIABILITY HEURISTICS
        // =========================================================================
        printStepHeader(5, "Feature Tree & Variability Heuristics (F-R & F-V Mapping)",
                "Derives domain feature names, splits mixed clusters, and classifies MANDATORY / OPTIONAL / ALTERNATIVE.");

        FeatureModelGenerator modelGenerator = new FeatureModelGenerator();
        ClusterNode featureRoot = modelGenerator.buildFeatureTree(rawClusters, nlpMap, similarityResult.weights);
        modelGenerator.evaluateVariabilityHeuristics(featureRoot, reqToVariantsMap, allVariants);

        Map<String, RequirementVariant> variantLookup = new LinkedHashMap<>();
        for (String variantName : allVariants) {
            variantLookup.put(variantName, new RequirementVariant(variantName));
        }

        List<RequirementVariabilityGroup> featureGroups = modelGenerator.createVariabilityGroups(
                featureRoot,
                requirementsMap,
                nlpMap,
                variantLookup,
                canonicalToVariantIds
        );

        System.out.println("Generated Feature Tree (" + featureGroups.size() + " Feature Groups):");
        for (RequirementVariabilityGroup group : featureGroups) {
            List<String> reqLabels = group.getElements().stream()
                    .map(RequirementVariability::getTraceabilityDisplay)
                    .toList();

            System.out.printf("  Group #%02d: %-28s | Type: %-11s | Variants: %-23s | Reqs (%d): %s%n",
                    group.getId(),
                    group.getLabel(),
                    group.getAttributeName(),
                    group.getOccurrences(),
                    reqLabels.size(),
                    reqLabels);
        }

        // =========================================================================
        // VERIFICATION: END-TO-END EXTRACTOR CONSISTENCY CHECK
        // =========================================================================
        printStepHeader(6, "End-to-End Extractor Verification & PCM Export",
                "Executes RequirementsVariabilityExtractor.performAutomaticMining() and writes pcm.csv.");

        RequirementsVariabilityExtractor<RequirementVariant, RequirementVariability> extractor =
                new RequirementsVariabilityExtractor<>();
        List<IVariabilityGroup<RequirementVariant, RequirementVariability>> endToEndGroups =
                extractor.performAutomaticMining(DEMO_DATA_PATH, null);

        System.out.println("End-to-End Result: " + extractor.getVariants().size() + " Variants, "
                + extractor.getElements().size() + " Unique Elements, "
                + endToEndGroups.size() + " Feature Groups (pcm.csv updated).");
    }

    // -------------------------------------------------------------------------
    // Helper Methods for Ingestion & Formatted Output
    // -------------------------------------------------------------------------

    /**
     * Description: Parses variant files in the demo folder and logs deduplication and ID collision events.
     */
    private static int loadDemoVariants(Path dirPath,
                                        Map<String, String> requirementsMap,
                                        Map<String, Set<String>> reqToVariantsMap,
                                        Map<String, Map<String, String>> canonicalToVariantIds,
                                        List<String> ingestionLog) throws IOException {
        int rawCount = 0;
        Map<String, String> normalizedTextToId = new HashMap<>();

        try (Stream<Path> files = Files.list(dirPath)) {
            List<Path> variantFiles = files.filter(Files::isRegularFile).sorted().toList();
            for (Path file : variantFiles) {
                String fileName = file.getFileName().toString();
                int dotIdx = fileName.lastIndexOf('.');
                String variantName = (dotIdx > 0) ? fileName.substring(0, dotIdx) : fileName;

                for (String line : Files.readAllLines(file)) {
                    String trimmed = line.trim();
                    if (trimmed.isEmpty()) continue;

                    String[] parts = trimmed.split(";", 2);
                    if (parts.length < 2) continue;

                    rawCount++;
                    String rawId = parts[0].trim();
                    String text = parts[1].trim();
                    String normText = text.toLowerCase()
                            .replace("ß", "ss")
                            .replaceAll("\\s+", " ")
                            .replaceAll("[.!;]+$", "")
                            .trim();

                    if (normalizedTextToId.containsKey(normText)) {
                        String canonicalId = normalizedTextToId.get(normText);
                        reqToVariantsMap.computeIfAbsent(canonicalId, k -> new LinkedHashSet<>()).add(variantName);
                        canonicalToVariantIds.computeIfAbsent(canonicalId, k -> new LinkedHashMap<>())
                                .put(variantName, rawId);

                        if (!canonicalId.equals(rawId)) {
                            ingestionLog.add("Merged duplicate text across different IDs: '" + rawId + "' (" + variantName
                                    + ") -> canonical '" + canonicalId + "'");
                        }
                    } else {
                        String finalId = requirementsMap.containsKey(rawId)
                                ? variantName + "_" + rawId
                                : rawId;

                        if (!finalId.equals(rawId)) {
                            ingestionLog.add("Resolved ID collision with distinct text: '" + rawId + "' (" + variantName
                                    + ") -> scoped '" + finalId + "'");
                        }

                        requirementsMap.put(finalId, text);
                        normalizedTextToId.put(normText, finalId);
                        reqToVariantsMap.computeIfAbsent(finalId, k -> new LinkedHashSet<>()).add(variantName);
                        canonicalToVariantIds.computeIfAbsent(finalId, k -> new LinkedHashMap<>())
                                .put(variantName, rawId);
                    }
                }
            }
        }
        return rawCount;
    }

    private static void printMatrixSnippet(double[][] matrix, List<String> reqIds, int limit) {
        int n = Math.min(limit, matrix.length);
        System.out.println("Similarity Matrix Snippet (first " + n + "x" + n + " requirements):");
        System.out.print("          ");
        for (int j = 0; j < n; j++) {
            System.out.printf("%-8s", reqIds.get(j));
        }
        System.out.println();
        for (int i = 0; i < n; i++) {
            System.out.printf("  %-8s", reqIds.get(i));
            for (int j = 0; j < n; j++) {
                System.out.printf(Locale.US, "%-8.2f", matrix[i][j]);
            }
            System.out.println();
        }
    }

    private static void printSamplePairSimilarity(double[][] matrix,
                                                  List<String> reqIds,
                                                  String idA,
                                                  String idB,
                                                  String label) {
        int idxA = reqIds.indexOf(idA);
        int idxB = reqIds.indexOf(idB);
        if (idxA >= 0 && idxB >= 0) {
            System.out.printf(Locale.US, "  * %s [%s <-> %s]: %.4f%n", label, idA, idB, matrix[idxA][idxB]);
        }
    }

    private static void printBanner(String title) {
        System.out.println("=========================================================================");
        System.out.println("  " + title);
        System.out.println("=========================================================================");
    }

    private static void printStepHeader(int stepNumber, String title, String description) {
        System.out.println("\n-------------------------------------------------------------------------");
        System.out.println("STEP " + stepNumber + ": " + title);
        System.out.println("Info:   " + description);
        System.out.println("-------------------------------------------------------------------------");
    }
}