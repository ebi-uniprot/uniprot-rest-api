package org.uniprot.api.common.repository.stream.common;

import java.io.IOException;
import java.time.Duration;
import java.util.Collections;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.concurrent.TimeoutException;

import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.client.solrj.SolrRequest.METHOD;
import org.apache.solr.client.solrj.SolrServerException;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.params.CursorMarkParams;

import lombok.extern.slf4j.Slf4j;
import net.jodah.failsafe.Failsafe;
import net.jodah.failsafe.RetryPolicy;

/**
 * Queries Solr using cursorMark pagination and exposes the matching IDs as an {@link Iterable}.
 * Each page fetch is retried independently via Failsafe without losing cursor position.
 */
@Slf4j
public class CursorMarkSolrIterable implements Iterable<String> {
    private static final int MAX_RETRIES = 15;
    private static final int RETRY_DELAY_MILLIS = 500;
    private static final int DEFAULT_PAGE_SIZE = 10_000;

    private final SolrClient solrClient;
    private final String collection;
    private final SolrQuery baseQuery;
    private final String idField;
    private final int pageSize;
    private final RetryPolicy<QueryResponse> retryPolicy;

    public CursorMarkSolrIterable(
            SolrClient solrClient, String collection, SolrQuery baseQuery, String idField) {
        this(solrClient, collection, baseQuery, idField, DEFAULT_PAGE_SIZE);
    }

    public CursorMarkSolrIterable(
            SolrClient solrClient,
            String collection,
            SolrQuery baseQuery,
            String idField,
            int pageSize) {
        this.solrClient = solrClient;
        this.collection = collection;
        this.baseQuery = baseQuery.getCopy();
        this.idField = idField;
        this.pageSize = pageSize;

        // Ensure query has required fields and deterministic sort for cursorMark
        this.baseQuery.setFields(idField);
        this.baseQuery.setRows(pageSize);
        this.baseQuery.setSorts(baseQuery.getSorts());
        ensureUniqueKeySort(this.baseQuery, idField);

        this.retryPolicy =
                new RetryPolicy<QueryResponse>()
                        .handleIf(CursorMarkSolrIterable::isRetryable)
                        .withDelay(Duration.ofMillis(RETRY_DELAY_MILLIS))
                        .withMaxRetries(MAX_RETRIES)
                        .onRetry(
                                event ->
                                        log.warn(
                                                "Retrying cursorMark query on collection {} (attempt {} of {}), cause: {}",
                                                collection,
                                                event.getAttemptCount(),
                                                MAX_RETRIES + 1,
                                                event.getLastFailure().toString()));
    }

    private void ensureUniqueKeySort(SolrQuery query, String uniqueField) {
        boolean hasUniqueSort =
                query.getSorts().stream().anyMatch(sort -> sort.getItem().equals(uniqueField));
        if (!hasUniqueSort) {
            query.addSort(uniqueField, SolrQuery.ORDER.asc);
        }
    }

    @Override
    public Iterator<String> iterator() {
        return new Iterator<String>() {
            private String currentCursor = CursorMarkParams.CURSOR_MARK_START;
            private Iterator<SolrDocument> currentBatch = Collections.emptyIterator();
            private boolean atEnd = false;
            private long recordCount = 0;

            @Override
            public boolean hasNext() {
                while (!atEnd && !currentBatch.hasNext()) {
                    fetchNextBatch();
                }
                return !atEnd;
            }

            @Override
            public String next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                SolrDocument doc = currentBatch.next();
                String value = validateAndExtractId(doc);
                recordCount++;
                return value;
            }

            private void fetchNextBatch() {
                SolrQuery pageQuery = baseQuery.getCopy();
                pageQuery.set(CursorMarkParams.CURSOR_MARK_PARAM, currentCursor);

                QueryResponse response;
                try {
                    response =
                            Failsafe.with(retryPolicy)
                                    .get(
                                            () ->
                                                    solrClient.query(
                                                            collection, pageQuery, METHOD.POST));
                } catch (Exception e) {
                    log.error(
                            "Failed to query Solr collection {} after {} records; cursor page retry policy exhausted (configured max retries: {}, cursor: {})",
                            collection,
                            recordCount,
                            MAX_RETRIES,
                            currentCursor,
                            e);
                    throw new IllegalStateException(
                            "Error whilst iterating through Solr cursorMark results", e);
                }

                String nextCursor = response.getNextCursorMark();
                if (nextCursor == null) {
                    throw new IllegalStateException(
                            "Solr response did not include nextCursorMark after %d records"
                                    .formatted(recordCount));
                }

                if (currentCursor.equals(nextCursor) || response.getResults().isEmpty()) {
                    log.info(
                            "Solr cursorMark stream for {} reached EOF after {} records",
                            collection,
                            recordCount);
                    atEnd = true;
                    currentBatch = Collections.emptyIterator();
                } else {
                    currentCursor = nextCursor;
                    currentBatch = response.getResults().iterator();
                }
            }

            private String validateAndExtractId(SolrDocument doc) {
                Object rawValue = doc.getFieldValue(idField);
                String value = rawValue != null ? rawValue.toString() : null;
                if (value == null || value.isBlank()) {
                    throw new IllegalStateException(
                            "Solr collection %s returned a document without field '%s' after %d records"
                                    .formatted(collection, idField, recordCount));
                }
                return value;
            }
        };
    }

    private static boolean isRetryable(Throwable failure) {
        Throwable cause = failure;
        while (cause != null) {
            if (cause instanceof IOException
                    || cause instanceof SolrServerException
                    || cause instanceof TimeoutException) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }
}
