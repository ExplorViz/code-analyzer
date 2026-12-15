package net.explorviz.code.analysis.export;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import net.explorviz.code.proto.AnalysisRunData;
import net.explorviz.code.proto.CommitData;
import net.explorviz.code.proto.FileData;
import net.explorviz.code.proto.StateData;
import net.explorviz.code.proto.TrackableResourceEvent;

/**
 * A DataExporter handles the export of {@link FileData}, {@link CommitData} and request of {@link
 * StateData}.
 */
public interface DataExporter {

  /**
   * Marker that producers may put on the queue of {@link #persistFilesFromQueueInBatches} after
   * counting down the latch. It wakes the consumer right away, which otherwise only notices the end
   * of the analysis once its current poll times out. Compared by identity and never persisted.
   */
  FileData END_OF_FILES = FileData.newBuilder().setFilePath("\u0000end-of-files").build();

  StateData getStateData(
      final String repositoryName,
      final String branchName,
      final String token,
      final Map<String, String> applicationPaths,
      final String repositoryUrl,
      final boolean skipLatestCommitLookup);

  /**
   * Records that an analysis run started, together with its configuration. Exporters that do not
   * keep a record of analysis runs ignore it.
   */
  default void persistAnalysisRun(final AnalysisRunData analysisRun) {}

  void persistFile(final FileData fileData);

  /**
   * Persists a batch of files in a single operation. The default implementation calls {@link
   * #persistFile} for each file sequentially; exporters that support client-streaming gRPC should
   * override this to use {@code PersistFiles}.
   */
  default void persistFilesBatch(final List<FileData> files) {
    files.forEach(this::persistFile);
  }

  /**
   * Drains {@code completedFiles} as files arrive and dispatches them to {@link #persistFilesBatch}
   * in chunks of {@code batchSize}. Runs concurrently with the analysis pipeline; call {@code
   * analysisFinished.countDown()} once all producers have finished to signal the final flush.
   *
   * <p>Uses a single batch accumulator so each commit produces at most {@code ceil(fileCount /
   * batchSize)} batches. Concurrent sends are limited by {@code maxConcurrentSends}.
   *
   * <p>The queue is always drained completely. If a batch could not be persisted, the first failure
   * is rethrown once all sends have finished, and no further batches are sent.
   *
   * <p>Producers should offer {@link #END_OF_FILES} after counting down the latch, so that the
   * final flush is not delayed until the current poll times out.
   */
  default void persistFilesFromQueueInBatches(
      final BlockingQueue<FileData> completedFiles,
      final CountDownLatch analysisFinished,
      final int batchSize) {
    persistFilesFromQueueInBatches(completedFiles, analysisFinished, batchSize, 1);
  }

  /**
   * Like {@link #persistFilesFromQueueInBatches(BlockingQueue, CountDownLatch, int)} but allows up
   * to {@code maxConcurrentSends} gRPC batch sends in flight.
   */
  default void persistFilesFromQueueInBatches(
      final BlockingQueue<FileData> completedFiles,
      final CountDownLatch analysisFinished,
      final int batchSize,
      final int maxConcurrentSends) {
    final int effectiveBatchSize = Math.max(1, batchSize);
    final int effectiveConcurrency = Math.max(1, maxConcurrentSends);
    final Semaphore sendPermits = new Semaphore(effectiveConcurrency);
    final List<Thread> sendThreads = new ArrayList<>();
    final List<FileData> batch = new ArrayList<>(effectiveBatchSize);
    final AtomicReference<Throwable> sendFailure = new AtomicReference<>();
    try {
      while (analysisFinished.getCount() > 0 || !completedFiles.isEmpty()) {
        final FileData fileData = completedFiles.poll(100, TimeUnit.MILLISECONDS);
        if (fileData == null || fileData == END_OF_FILES) {
          continue;
        }
        batch.add(fileData);
        if (batch.size() >= effectiveBatchSize) {
          dispatchPersistBatch(batch, sendPermits, sendThreads, sendFailure);
        }
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
    dispatchPersistBatch(batch, sendPermits, sendThreads, sendFailure);
    waitForPersistSendThreads(sendThreads);

    final Throwable failure = sendFailure.get();
    if (failure instanceof RuntimeException runtimeException) {
      throw runtimeException;
    } else if (failure instanceof Error error) {
      throw error;
    } else if (failure != null) {
      throw new IllegalStateException("Failed to persist file data", failure);
    }
  }

  private void dispatchPersistBatch(
      final List<FileData> batch,
      final Semaphore sendPermits,
      final List<Thread> sendThreads,
      final AtomicReference<Throwable> sendFailure) {
    if (batch.isEmpty()) {
      return;
    }
    if (sendFailure.get() != null) {
      // The commit is already known to be incomplete; keep draining without sending.
      batch.clear();
      return;
    }
    try {
      sendPermits.acquire();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return;
    }
    final List<FileData> toSend = List.copyOf(batch);
    batch.clear();
    sendThreads.add(
        Thread.ofVirtual()
            .start(
                () -> {
                  try {
                    persistFilesBatch(toSend);
                  } catch (RuntimeException | Error e) {
                    sendFailure.compareAndSet(null, e);
                  } finally {
                    sendPermits.release();
                  }
                }));
  }

  private void waitForPersistSendThreads(final List<Thread> sendThreads) {
    boolean interrupted = false;
    for (final Thread sendThread : sendThreads) {
      try {
        sendThread.join();
      } catch (InterruptedException e) {
        interrupted = true;
      }
    }
    if (interrupted) {
      Thread.currentThread().interrupt();
    }
  }

  /**
   * Persists files as they become available on the queue, while analysis is still running. Uses
   * {@link Runtime#availableProcessors()} minus one when parallelism is not positive.
   */
  default void persistFilesFromQueue(
      final BlockingQueue<FileData> completedFiles, final CountDownLatch analysisFinished) {
    final int parallelism = Math.max(1, Runtime.getRuntime().availableProcessors() - 1);
    persistFilesFromQueue(completedFiles, analysisFinished, parallelism);
  }

  /**
   * Persists files as they become available on the queue, while analysis is still running, using up
   * to {@code parallelism} concurrent persist operations.
   */
  default void persistFilesFromQueue(
      final BlockingQueue<FileData> completedFiles,
      final CountDownLatch analysisFinished,
      final int parallelism) {
    final int effectiveParallelism = Math.max(1, parallelism);
    final Semaphore inFlightPermits = new Semaphore(effectiveParallelism);
    try {
      while (analysisFinished.getCount() > 0
          || !completedFiles.isEmpty()
          || inFlightPermits.availablePermits() < effectiveParallelism) {
        inFlightPermits.acquire();
        final FileData fileData;
        try {
          fileData = completedFiles.poll(100, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
          inFlightPermits.release();
          Thread.currentThread().interrupt();
          return;
        }
        if (fileData == null) {
          inFlightPermits.release();
          continue;
        }
        Thread.ofVirtual()
            .start(
                () -> {
                  try {
                    persistFile(fileData);
                  } finally {
                    inFlightPermits.release();
                  }
                });
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  default void relinkResourceEvents(String token, String repoName) {}

  void persistCommit(final CommitData commitData);

  void persistTrackableResourceEvent(final TrackableResourceEvent trackableResourceEvent);

  default void persistTrackableResourceEventBatch(
      final List<TrackableResourceEvent> trackableResourceEvents) {
    for (final TrackableResourceEvent trackableResourceEvent : trackableResourceEvents) {
      persistTrackableResourceEvent(trackableResourceEvent);
    }
  }

  boolean isRemote();

  boolean isInvalidCommitHash(final String hash);
}
