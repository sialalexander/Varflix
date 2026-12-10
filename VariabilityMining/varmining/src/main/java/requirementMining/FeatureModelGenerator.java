package requirementMining;

import requirementMining.SimilarityNetworkCalculator.WordWeighting;
import requirementMining.helper.ClusterNode;
import requirementMining.helper.ClusterNode.VariabilityType;
import requirementMining.helper.NLPResult;
import varflixModel.requirements.RequirementVariability;
import varflixModel.requirements.RequirementVariabilityGroup;
import varflixModel.requirements.RequirementVariant;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Description: Constructs the feature tree from HAC clusters (F-R mapping), evaluates variability heuristics
 * (Mandatory, Optional, Alternative) via R-V mapping, and produces IVariabilityGroup instances.
 */
public class FeatureModelGenerator {

    // Retained NLP context and naming registry to support dynamic feature naming when splitting mixed clusters
    private Map<String, NLPResult> nlpResults;
    private WordWeighting wordWeighting;
    private Set<String> usedNames;

    /**
     * Description: Assigns descriptive feature names to clusters and constructs the root Feature Tree (F-R Mapping).
     *
     * @param clusters        Clusters produced by HACClusterer.
     * @param nlpResults      Preprocessed NLP results per requirement ID.
     * @param wordWeighting   IDF + syntactic POS weighting helper from SimilarityResult.
     * @return Root ClusterNode containing all extracted feature nodes as children.
     */
    public ClusterNode buildFeatureTree(List<ClusterNode> clusters,
                                        Map<String, NLPResult> nlpResults,
                                        WordWeighting wordWeighting) {
        // Store NLP context and naming set as instance fields for subsequent cluster splitting
        this.nlpResults = nlpResults;
        this.wordWeighting = wordWeighting;
        this.usedNames = new HashSet<>();

        ClusterNode root = new ClusterNode(0, Collections.emptyList(), 1.0);
        root.setFeatureName("SystemRoot");
        root.setVariabilityType(VariabilityType.MANDATORY);

        for (ClusterNode cluster : clusters) {
            // Extracted unique feature naming into a reusable helper method
            assignUniqueName(cluster);
            root.addChild(cluster);
        }

        return root;
    }

    /**
     * Description: Evaluates Mandatory, Optional, and Alternative heuristics by linking the F-R mapping
     * with the Requirement-to-Variant (R-V) mapping.
     *
     * @param featureRoot                Root node of the feature tree.
     * @param requirementToVariantsMap   R-V mapping (Requirement ID -> Set of Variant names).
     * @param allVariantNames            Complete set of system variants (V1, V2, ...).
     */
    public void evaluateVariabilityHeuristics(ClusterNode featureRoot,
                                              Map<String, Set<String>> requirementToVariantsMap,
                                              Set<String> allVariantNames) {
        // 0. Split mixed clusters whose requirements belong to different variant sets to isolate optional sub-features and alternative candidates
        int nextClusterId = featureRoot.getChildren().stream()
                .mapToInt(ClusterNode::getClusterId)
                .max()
                .orElse(0) + 1;

        List<ClusterNode> refinedFeatures = new ArrayList<>();
        Map<ClusterNode, Integer> originClusterId = new IdentityHashMap<>();

        for (ClusterNode cluster : featureRoot.getChildren()) {
            Map<Set<String>, List<String>> reqsByVariants = new LinkedHashMap<>();
            for (String reqId : cluster.getRequirementIds()) {
                Set<String> reqVariants = requirementToVariantsMap.getOrDefault(reqId, Collections.emptySet());
                reqsByVariants.computeIfAbsent(reqVariants, k -> new ArrayList<>()).add(reqId);
            }

            if (reqsByVariants.size() <= 1) {
                refinedFeatures.add(cluster);
            } else {
                if (usedNames != null) {
                    usedNames.remove(cluster.getFeatureName());
                }
                for (List<String> subReqIds : reqsByVariants.values()) {
                    ClusterNode subNode = new ClusterNode(nextClusterId++, subReqIds, 1.0);
                    assignUniqueName(subNode);
                    refinedFeatures.add(subNode);
                    originClusterId.put(subNode, cluster.getClusterId());
                }
            }
        }

        featureRoot.getChildren().clear();
        for (ClusterNode refined : refinedFeatures) {
            featureRoot.addChild(refined);
        }

        List<ClusterNode> features = featureRoot.getChildren();

        // 1. Compute Feature-to-Variant (F-V) mapping and classify Mandatory vs. Optional
        for (ClusterNode feature : features) {
            for (String reqId : feature.getRequirementIds()) {
                Set<String> reqVariants = requirementToVariantsMap.getOrDefault(reqId, Collections.emptySet());
                feature.addVariants(reqVariants);
            }

            Set<String> featureVariants = feature.getVariants();
            if (!allVariantNames.isEmpty() && featureVariants.containsAll(allVariantNames)) {
                feature.setVariabilityType(VariabilityType.MANDATORY);
            } else {
                feature.setVariabilityType(VariabilityType.OPTIONAL);
            }
        }

        // 2. Detect Alternative (XOR) feature pairs: mutually exclusive optional features covering all variants
        List<ClusterNode> optionalFeatures = features.stream()
                .filter(f -> f.getVariabilityType() == VariabilityType.OPTIONAL && !f.getVariants().isEmpty())
                .toList();

        for (int i = 0; i < optionalFeatures.size(); i++) {
            for (int j = i + 1; j < optionalFeatures.size(); j++) {
                ClusterNode fA = optionalFeatures.get(i);
                ClusterNode fB = optionalFeatures.get(j);

                // Ensure Alternative (XOR) pairing only applies to sub-features split from the same semantic origin cluster
                boolean sameOrigin = originClusterId.containsKey(fA)
                        && Objects.equals(originClusterId.get(fA), originClusterId.get(fB));
                boolean disjoint = Collections.disjoint(fA.getVariants(), fB.getVariants());
                Set<String> union = new HashSet<>(fA.getVariants());
                union.addAll(fB.getVariants());

                if (sameOrigin && disjoint && union.equals(allVariantNames)) {
                    fA.setVariabilityType(VariabilityType.ALTERNATIVE);
                    fB.setVariabilityType(VariabilityType.ALTERNATIVE);
                }
            }
        }
    }

    /**
     * Description: Converts evaluated feature nodes into RequirementVariabilityGroup instances (Step 2.5).
     *
     * @param featureRoot     Root node of the evaluated feature tree.
     * @param rawRequirements Map of requirement IDs to original requirement descriptions.
     * @param variantLookup   Map of variant names to canonical RequirementVariant instances.
     * @return List of RequirementVariabilityGroup objects ready for PCM export and GUI visualization.
     */
    public List<RequirementVariabilityGroup> createVariabilityGroups(ClusterNode featureRoot,
                                                                     Map<String, String> rawRequirements,
                                                                     Map<String, RequirementVariant> variantLookup) {
        return createVariabilityGroups(featureRoot, rawRequirements, Collections.emptyMap(), variantLookup, Collections.emptyMap());
    }

    // Kept 4-argument overload backwards-compatible for isolated tests by delegating with empty source ID map
    public List<RequirementVariabilityGroup> createVariabilityGroups(ClusterNode featureRoot,
                                                                     Map<String, String> rawRequirements,
                                                                     Map<String, NLPResult> nlpResults,
                                                                     Map<String, RequirementVariant> variantLookup) {
        return createVariabilityGroups(featureRoot, rawRequirements, nlpResults, variantLookup, Collections.emptyMap());
    }

    // Overloaded createVariabilityGroups accepting canonicalToVariantIds to attach per-variant source ReqIDs
    public List<RequirementVariabilityGroup> createVariabilityGroups(ClusterNode featureRoot,
                                                                     Map<String, String> rawRequirements,
                                                                     Map<String, NLPResult> nlpResults,
                                                                     Map<String, RequirementVariant> variantLookup,
                                                                     Map<String, Map<String, String>> canonicalToVariantIds) {
        List<RequirementVariabilityGroup> groups = new ArrayList<>();

        for (ClusterNode feature : featureRoot.getChildren()) {
            List<RequirementVariability> elements = new ArrayList<>();
            for (String reqId : feature.getRequirementIds()) {
                String desc = rawRequirements.getOrDefault(reqId, "");
                NLPResult nlp = (nlpResults != null) ? nlpResults.get(reqId) : null;

                List<String> lemmas = (nlp != null && nlp.lemmas != null)
                        ? Arrays.asList(nlp.lemmas)
                        : Collections.emptyList();
                List<String> posTags = (nlp != null && nlp.tags != null)
                        ? Arrays.asList(nlp.tags)
                        : Collections.emptyList();

                // Pass variant-specific source ReqIDs (e.g., Basic -> REQ-60, Comfort -> REQ-70) for traceability
                Map<String, String> sourceIds = (canonicalToVariantIds != null)
                        ? canonicalToVariantIds.getOrDefault(reqId, Collections.emptyMap())
                        : Collections.emptyMap();

                elements.add(new RequirementVariability(reqId, desc, feature.getFeatureName(), lemmas, posTags, sourceIds));
            }

            RequirementVariabilityGroup group = new RequirementVariabilityGroup(
                    feature.getClusterId(),
                    feature.getFeatureName(),
                    elements
            );
            group.setAttributeName(feature.getVariabilityType().name());

            for (String variantName : feature.getVariants()) {
                RequirementVariant variantObj = variantLookup.get(variantName);
                if (variantObj != null) {
                    group.addOccurrence(variantObj);
                }
            }

            groups.add(group);
        }

        return groups;
    }

    /**
     * Description: Assigns a unique, domain-derived feature label to a cluster or split sub-cluster node.
     *
     * @param node ClusterNode whose feature name should be generated and registered.
     */
    private void assignUniqueName(ClusterNode node) {
        String baseName = (nlpResults != null && wordWeighting != null)
                ? generateFeatureName(node.getRequirementIds(), nlpResults, wordWeighting)
                : "Feature_" + String.join("_", node.getRequirementIds());

        if (usedNames == null) {
            usedNames = new HashSet<>();
        }

        String uniqueName = baseName;
        int suffix = 2;
        while (usedNames.contains(uniqueName)) {
            uniqueName = baseName + "_" + suffix++;
        }
        usedNames.add(uniqueName);
        node.setFeatureName(uniqueName);
    }

    /**
     * Derives a concise feature label from the highest-weighted domain terms (nouns/verbs) in the cluster.
     */
    private String generateFeatureName(List<String> reqIds,
                                       Map<String, NLPResult> nlpResults,
                                       WordWeighting wordWeighting) {
        Map<String, Double> termScores = new LinkedHashMap<>();

        for (String reqId : reqIds) {
            NLPResult nlp = nlpResults.get(reqId);
            if (nlp == null || nlp.lemmas == null) continue;

            for (int i = 0; i < nlp.lemmas.length; i++) {
                String lemma = nlp.lemmas[i];
                String tag = (nlp.tags != null && i < nlp.tags.length) ? nlp.tags[i] : "";

                if (lemma == null || lemma.length() < 3) continue;
                // Focus on content words (Nouns, Verbs, Adjectives)
                if (!(tag.startsWith("N") || tag.startsWith("V") || tag.startsWith("ADJ") || tag.startsWith("JJ"))) {
                    continue;
                }

                String normalized = lemma.toLowerCase();
                double weight = wordWeighting.getWeight(normalized, tag);
                termScores.merge(normalized, weight, Double::sum);
            }
        }

        List<String> topTerms = termScores.entrySet().stream()
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(2)
                .map(e -> capitalize(e.getKey()))
                .collect(Collectors.toList());

        if (topTerms.isEmpty()) {
            return "Feature_" + String.join("_", reqIds);
        }
        return String.join(" ", topTerms);
    }

    private String capitalize(String word) {
        if (word == null || word.isEmpty()) return word;
        return Character.toUpperCase(word.charAt(0)) + word.substring(1);
    }
}