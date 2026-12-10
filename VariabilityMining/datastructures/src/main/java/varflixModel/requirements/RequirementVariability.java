package varflixModel.requirements;

import varflixModel.IVariability;

import java.util.*;
import java.util.stream.Collectors;

public class RequirementVariability implements IVariability {

    private final String requirementId;
    private String description;
    private String featureName;
    private List<String> lemmas;
    private List<String> posTags;
    // Stores variant-specific original ReqIDs for traceability (e.g., {"Basic": "REQ-60", "Comfort": "REQ-70"})
    private Map<String, String> variantSourceIds;

    public RequirementVariability(String requirementId, String description) {
        this(requirementId, description, null, Collections.emptyList(), Collections.emptyList(), Collections.emptyMap());
    }

    public RequirementVariability(String requirementId, String description, String featureName) {
        this(requirementId, description, featureName, Collections.emptyList(), Collections.emptyList(), Collections.emptyMap());
    }

    public RequirementVariability(String requirementId,
                                  String description,
                                  String featureName,
                                  List<String> lemmas,
                                  List<String> posTags) {
        this(requirementId, description, featureName, lemmas, posTags, Collections.emptyMap());
    }

    // Overloaded constructor accepting per-variant source ReqIDs while keeping existing constructors backwards-compatible
    public RequirementVariability(String requirementId,
                                  String description,
                                  String featureName,
                                  List<String> lemmas,
                                  List<String> posTags,
                                  Map<String, String> variantSourceIds) {
        this.requirementId = requirementId;
        this.description = description;
        this.featureName = featureName;
        this.lemmas = (lemmas != null) ? new ArrayList<>(lemmas) : new ArrayList<>();
        this.posTags = (posTags != null) ? new ArrayList<>(posTags) : new ArrayList<>();
        this.variantSourceIds = (variantSourceIds != null) ? new LinkedHashMap<>(variantSourceIds) : new LinkedHashMap<>();
    }

    @Override
    public int getId() {
        return (requirementId != null) ? (requirementId.hashCode() & Integer.MAX_VALUE) : 0;
    }

    @Override
    public String getLocation() {
        return (featureName != null && !featureName.trim().isEmpty()) ? featureName : "Root";
    }

    @Override
    public String getElementName() {
        return requirementId;
    }

    public String getRequirementId() {
        return requirementId;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getFeatureName() {
        return featureName;
    }

    public void setFeatureName(String featureName) {
        this.featureName = featureName;
    }

    public List<String> getLemmas() {
        return Collections.unmodifiableList(lemmas);
    }

    public void setLemmas(List<String> lemmas) {
        this.lemmas = (lemmas != null) ? new ArrayList<>(lemmas) : new ArrayList<>();
    }

    public List<String> getPosTags() {
        return Collections.unmodifiableList(posTags);
    }

    public void setPosTags(List<String> posTags) {
        this.posTags = (posTags != null) ? new ArrayList<>(posTags) : new ArrayList<>();
    }

    // Traceability accessors for variant-specific original ReqIDs
    public Optional<String> getSourceIdForVariant(String variantName) {
        return Optional.ofNullable(variantSourceIds.get(variantName));
    }

    public Map<String, String> getVariantSourceIds() {
        return Collections.unmodifiableMap(variantSourceIds);
    }

    public void setVariantSourceIds(Map<String, String> variantSourceIds) {
        this.variantSourceIds = (variantSourceIds != null) ? new LinkedHashMap<>(variantSourceIds) : new LinkedHashMap<>();
    }

    // Returns true if this element merged duplicate requirements with different original ReqIDs across variants
    public boolean hasMergedIds() {
        return new HashSet<>(variantSourceIds.values()).size() > 1;
    }

    // Formats the canonical ID together with variant-specific source IDs only when distinct IDs were merged
    public String getTraceabilityDisplay() {
        if (!hasMergedIds()) {
            return requirementId;
        }
        String mapping = variantSourceIds.entrySet().stream()
                .map(e -> e.getKey() + ": " + e.getValue())
                .collect(Collectors.joining(", "));
        return requirementId + " (" + mapping + ")";
    }

    @Override
    public String toString() {
        // Displays per-variant ID mapping automatically when duplicate texts with different IDs were merged
        return getTraceabilityDisplay() + ": " + description;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof RequirementVariability)) return false;
        RequirementVariability that = (RequirementVariability) o;
        return Objects.equals(requirementId, that.requirementId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(requirementId);
    }
}