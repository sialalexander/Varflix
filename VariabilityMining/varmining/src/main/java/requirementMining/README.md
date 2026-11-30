# Requirement Preprocessor

## Description
Tokenizes raw requirement texts and filters out domain-cleaned German and English stopwords while preserving modal verbs and negations. It then applies Apache OpenNLP models to assign Part-of-Speech (POS) tags and extract base word forms (lemmas) for each requirement.

## External Resources

### Libraries
- `org.apache.opennlp` - `opennlp-tools` (version 2.5.12)
    - Used for tokenization, POS tagging, and lemmatization
- `com.fasterxml.jackson.core` - `jackson-databind` (version 2.15.2)
    - Used for loading JSON stopword lists

### Stop Word List
German and English

The lists are copied into the resources folder:
- German: https://github.com/stopwords-iso/stopwords-de
- English: https://github.com/stopwords-iso/stopwords-en

For the correct analysis of software requirements, standard stop word lists were cleaned. Certain words must **not** be removed, as otherwise the logic, binding nature, and domain context of the requirements would be destroyed.

The following word groups were removed from the JSON files (`stopwords-de.json` / `stopwords-en.json`):

- **Modal Verbs (Binding Nature & Priority):**
    - **DE:** muss, musst, müssen, soll, sollen, sollte, kann, können, darf, dürfen, wird, werden, würde
    - **EN:** shall, must, should, can, cannot, could, may, might, will, won't, would, ought

- **Negations (Logic Preservation):**
    - **DE:** nicht, nichts, kein, keine, keinem, keinen, keiner, keines, nie, niemand
    - **EN:** not, no, none, nothing, neither, nor, never

- **Domain-Specific Verbs & Nouns (Software Engineering):**
    - **DE:** machen, tun, recht, ordnung
    - **EN:** system, test, describe, need, specify, use, value, problem, information, results

### NLP Models Used (`src/main/resources/requirementMining/models/`)

The binary files required for POS tagging (Part of Speech) and lemmatization come from the official open-source models of the **Apache OpenNLP** project:

- **German:**
    - `de-pos-maxent.bin` (POS model)
    - `de-lemmatizer.bin` (Lemmatizer model)

- **English:**
    - `en-pos-maxent.bin` (POS model)
    - `en-lemmatizer.bin` (Lemmatizer model)

**Source / Downloads:**
- [Apache OpenNLP Models Documentation & Download](https://opennlp.apache.org/models.html)
- https://central.sonatype.com/artifact/org.apache.opennlp/opennlp-models-lemmatizer-de
- https://central.sonatype.com/artifact/org.apache.opennlp/opennlp-models-pos-de
- https://central.sonatype.com/artifact/org.apache.opennlp/opennlp-models-lemmatizer-en
- https://central.sonatype.com/artifact/org.apache.opennlp/opennlp-models-pos-en
- Version 1.3.0


# Similarity Network Calculator

## Description
Computes an $N \times N$ pairwise similarity matrix across preprocessed requirements by combining normalized BM25+ lexical scores with cosine similarities of weighted fastText word embeddings. Before calculation, it automatically trims the full pre-trained vector file (`wiki.xx.trimmed.vec`) to the dataset's vocabulary and weights terms using Inverse Document Frequency (IDF) and syntactic POS factors.

## External Resources

### Libraries
- `org.deeplearning4j` - `deeplearning4j-nlp` (version 1.0.0-M2.1)
    - Used to load pre-trained `Word2Vec` / `fastText` vector files via `WordVectorSerializer`

### Pre-trained Word Vectors (`fastText`)
German and English pre-trained wiki vectors are required for calculating similarity networks.

- **Documentation & Info:** [fastText Pretrained Vectors](https://fasttext.cc/docs/en/pretrained-vectors.html)

Due to their large file size, the vector files cannot be included directly in the repository and are excluded via `.gitignore`. They must be downloaded and added manually to the resources folder after cloning.

### Vector Downloads & Setup
1. Download the zip archives:
    - **German:** https://dl.fbaipublicfiles.com/fasttext/vectors-wiki/wiki.de.zip
    - **English:** https://dl.fbaipublicfiles.com/fasttext/vectors-wiki/wiki.en.zip
2. Extract the downloaded zip files.
3. Place the extracted `.vec` files into the designated resources folder (`models`).

### Runtime Vector Optimization (`wiki.xx.trimmed.vec`)
During the application execution, a shortened version (`wiki.xx.trimmed.vec`) is automatically created.
- **Purpose:** The vector space is trimmed down to only contain words relevant to the dataset for each run.
- **Benefit:** Significantly improves performance and reduces memory consumption during similarity calculations.


# HAC Clusterer

## Description
Converts the pairwise similarity matrix into a distance matrix and groups related requirements via Hierarchical Agglomerative Clustering (HAC) using Average Linkage (UPGMA). It evaluates candidate dendrogram cuts across internal validation indices (`SILHOUETTE`, `DUNN`, `CALINSKI_HARABAZ`, `COMBINED`) to automatically select the optimal number of feature clusters.


# Feature Model Generator

## Description
Constructs a feature hierarchy from clustered requirements by deriving concise feature names from the highest-weighted domain terms (F–R mapping). It then resolves Feature-to-Variant (F–V) mappings to classify each feature as `MANDATORY`, `OPTIONAL`, or `ALTERNATIVE` and converts the tree into `RequirementVariabilityGroup` instances.


# Requirements Variability Extractor

## Description
Serves as the main entry point implementing `IVariabilityExtractor` to orchestrate end-to-end variability mining from either a single requirements file or a directory of variant files (`ID;Description`). It automatically detects the input language, executes preprocessing, similarity calculation, clustering, and feature model generation, and exports the resulting Product Comparison Matrix to `pcm.csv`.


# Helper Classes (`requirementMining.helper`)

- **`ClusterNode`:** Represents a cluster or feature node in the hierarchy, storing its cluster ID, generated feature name, mapped requirement IDs, resolved variant names, `VariabilityType` (`MANDATORY`, `OPTIONAL`, `ALTERNATIVE`), merge distance, and child nodes.
- **`NLPModels`:** Holds the initialized Apache OpenNLP `POSTaggerME` and `Lemmatizer` model instances for the detected language.
- **`NLPResult`:** Stores the preprocessed arrays of filtered tokens, Part-of-Speech (POS) tags, and lemmas for a single requirement.
- **`SimilarityResult`:** Bundles the computed $N \times N$ pairwise similarity matrix together with the initialized `WordEmbeddingProvider` and `WordWeighting` instances.


# Data Structures (`datastructures` / `varflixModel.requirements`)

- **`RequirementVariability`:** Implements `IVariability` to represent an individual requirement (`requirementId`, `description`, assigned `featureName`, `lemmas`, `posTags`), mapping `getElementName()` to the requirement ID and `getLocation()` to the parent feature name.
- **`RequirementVariabilityGroup`:** Implements `IVariabilityGroup` to group related `RequirementVariability` elements under a named feature (`label`), storing its variability classification (`attributeName`) and variant `occurrences`.
- **`RequirementVariant`:** Implements `IVariant` to represent a distinct system variant derived from the input file name (e.g., `Basic`, `Comfort`, `Premium`).

### VarFlix Pipeline Integration
Because `RequirementsVariabilityExtractor` returns `List<IVariabilityGroup<RequirementVariant, RequirementVariability>>` and writes `pcm.csv`, these classes integrate directly into `VarflixAPI`, `FormalConceptAnalysis`, `UVLGenerator`, and `variability-gui` without requiring changes to core VarFlix interfaces.


# Testing (`requirementMining.test`)

- **`RequirementsVariabilityExtractorTester`:** Executes a four-stage console test suite validating NLP preprocessing (Group 1), similarity matrix and scenario pair behavior (Group 2), HAC threshold selection and feature model heuristics (Group 3), and end-to-end extraction runs (Group 4).
- **Test Data (`requirementMining/test/testData/`):** Contains semicolon-separated (`ID;Description`) German automotive Body Comfort System requirements split into `single/V1.txt` (16 requirements for single-variant testing) and `multi/` (`Basic.txt` with 8, `Comfort.txt` with 12, and `Premium.txt` with 16 requirements for multi-variant extraction).