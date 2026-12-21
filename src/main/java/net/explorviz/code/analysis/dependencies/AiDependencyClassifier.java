package net.explorviz.code.analysis.dependencies;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.explorviz.code.proto.AiCategory;
import net.explorviz.code.proto.DependencyData;
import net.explorviz.code.proto.LibraryData;

/**
 * Refines the classification of the {@link AiDependencyCatalog} with metadata from PyPI: known AI
 * libraries can get further categories, and AI packages missing in the catalog are added.
 */
@ApplicationScoped
public class AiDependencyClassifier {

  /** Number of packages of a file that are looked up at the same time. */
  private static final int LOOKUP_BATCH_SIZE = 20;

  @Inject /* package */ PypiMetadataService pypiMetadataService;

  /**
   * Refines the AI library of every dependency. Waits for the PyPI lookups.
   *
   * @param dependencies the dependencies as classified by the catalog
   * @return the dependencies in the same order
   */
  public List<DependencyData> refine(final List<DependencyData> dependencies) {
    final List<DependencyData> refined = new ArrayList<>(dependencies.size());
    for (int start = 0; start < dependencies.size(); start += LOOKUP_BATCH_SIZE) {
      final List<DependencyData> batch =
          dependencies.subList(start, Math.min(start + LOOKUP_BATCH_SIZE, dependencies.size()));
      final List<CompletableFuture<Optional<PypiMetadata>>> lookups =
          batch.stream().map(dependency -> pypiMetadataService.find(dependency.getName())).toList();
      for (int index = 0; index < batch.size(); index++) {
        final DependencyData dependency = batch.get(index);
        refined.add(
            lookups
                .get(index)
                .join()
                .map(metadata -> refine(dependency, metadata))
                .orElse(dependency));
      }
    }
    return refined;
  }

  private static DependencyData refine(
      final DependencyData dependency, final PypiMetadata metadata) {
    if (dependency.getLibrary().getAiCategoriesCount() == 0
        && !PypiCategoryMapper.isAiRelated(metadata)) {
      return dependency;
    }
    // The category of the catalog is the most reliable one and stays first
    final Set<AiCategory> categories =
        new LinkedHashSet<>(dependency.getLibrary().getAiCategoriesList());
    categories.addAll(PypiCategoryMapper.categories(metadata));
    if (categories.isEmpty()) {
      categories.add(AiCategory.OTHER_AI);
    }
    final String libraryName;
    if (dependency.hasLibrary()) {
      libraryName = dependency.getLibrary().getName();
    } else {
      libraryName = Optional.ofNullable(metadata.name()).orElse(dependency.getName());
    }
    return dependency.toBuilder()
        .setLibrary(LibraryData.newBuilder().setName(libraryName).addAllAiCategories(categories))
        .build();
  }
}
