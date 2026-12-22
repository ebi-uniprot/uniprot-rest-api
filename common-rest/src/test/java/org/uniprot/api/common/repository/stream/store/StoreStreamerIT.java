package org.uniprot.api.common.repository.stream.store;

import static java.util.Arrays.asList;
import static org.apache.solr.client.solrj.SolrRequest.METHOD.POST;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.uniprot.api.common.repository.stream.store.TupleStreamUtils.tupleStream;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.SolrQuery;
import org.apache.solr.client.solrj.io.stream.TupleStream;
import org.apache.solr.client.solrj.response.QueryResponse;
import org.apache.solr.common.SolrDocument;
import org.apache.solr.common.SolrDocumentList;
import org.apache.solr.common.util.NamedList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.uniprot.api.common.exception.ForbiddenRequestException;
import org.uniprot.api.common.repository.search.SolrRequest;
import org.uniprot.api.common.repository.search.SolrRequestConverter;
import org.uniprot.api.common.repository.stream.common.CursorMarkSolrStreamTemplate;
import org.uniprot.api.common.repository.stream.common.TupleStreamTemplate;
import org.uniprot.api.common.repository.stream.document.DocumentIdStream;
import org.uniprot.api.common.repository.stream.document.TupleStreamDocumentIdStream;
import org.uniprot.store.datastore.UniProtStoreClient;
import org.uniprot.store.datastore.voldemort.RetrievalException;
import org.uniprot.store.datastore.voldemort.VoldemortClient;
import org.uniprot.store.search.document.Document;

import lombok.extern.slf4j.Slf4j;
import net.jodah.failsafe.RetryPolicy;

/**
 * Created 22/08/18
 *
 * @author Edd
 */
@Slf4j
@ExtendWith(MockitoExtension.class)
class StoreStreamerIT {
    private static final String ID = "id";
    private static final int STORE_BATCH_SIZE = 2;
    private static final String FAKE_QUERY = "any query";
    private static final String FAKE_FILTER_QUERY = "any filter query";

    private SolrRequest solrRequest;
    @Mock private UniProtStoreClient<String> fakeStore;
    @Mock private VoldemortClient<String> fakeClient;

    @BeforeEach
    void setUp() {
        fakeStore = new FakeUniProtStoreClient(fakeClient);
        solrRequest =
                SolrRequest.builder().query(FAKE_QUERY).filterQuery(FAKE_FILTER_QUERY).build();
    }

    @Test
    void whenStoreExceptionDuringIdStreaming_thenEnsureExceptionThrown() {
        List<String> ids = asList("a", "b", "c", "d", "e");
        when(fakeClient.getEntries(anyIterable())).thenThrow(RetrievalException.class);
        StoreStreamer<String> storeStreamer = createSearchStoreStream(1, tupleStream(ids));

        assertThrows(
                RetrievalException.class,
                () ->
                        storeStreamer
                                .idsToStoreStream(solrRequest, StoreRequest.builder().build())
                                .collect(Collectors.toList()));
    }

    @Test
    void canIdStreamWithUnaryBatchSize() {
        StoreStreamer<String> storeStreamer =
                createSearchStoreStream(1, tupleStream(asList("a", "b", "c", "d", "e")));
        Stream<String> storeStream = storeStreamer.idsStream(solrRequest);
        List<String> results = storeStream.collect(Collectors.toList());
        assertThat(results, contains("a", "b", "c", "d", "e"));
    }

    @Test
    void downloadIdsUseCursorPagesInsteadOfTheEndpointStream() throws Exception {
        String collection = "uniprot";
        SolrClient solrClient = mock(SolrClient.class);
        DocumentIdStream endpointStream = mock(DocumentIdStream.class);
        StreamerConfigProperties streamConfig = new StreamerConfigProperties();
        streamConfig.setCollection(collection);
        streamConfig.setIdFieldName(ID);
        streamConfig.setStoreMaxCountToRetrieve(1);
        TupleStreamTemplate template =
                TupleStreamTemplate.builder()
                        .streamConfig(streamConfig)
                        .solrClient(solrClient)
                        .solrRequestConverter(new SolrRequestConverter())
                        .build();
        StoreStreamer<String> storeStreamer =
                new StoreStreamer<>(
                        StoreStreamerConfig.<String>builder()
                                .streamConfig(streamConfig)
                                .tupleStreamTemplate(template)
                                .documentIdStream(endpointStream)
                                .build());
        SolrRequest request =
                solrRequest.toBuilder()
                        .largeSolrStreamRestricted(false)
                        .queryField("content")
                        .sort(SolrQuery.SortClause.desc("score"))
                        .sort(SolrQuery.SortClause.desc("length"))
                        .build();
        when(solrClient.query(eq(collection), any(SolrQuery.class), eq(POST)))
                .thenReturn(cursorPage("next", "a"), cursorPage("end", "b"), cursorPage("end"));

        try (Stream<String> ids = storeStreamer.idsStreamForDownload(request)) {
            assertThat(ids.toList(), contains("a", "b"));
        }

        verifyNoInteractions(endpointStream);
        ArgumentCaptor<SolrQuery> queries = ArgumentCaptor.forClass(SolrQuery.class);
        verify(solrClient, times(3)).query(eq(collection), queries.capture(), eq(POST));
        assertThat(
                queries.getAllValues().stream().map(query -> query.get("cursorMark")).toList(),
                contains("*", "next", "end"));
        for (SolrQuery query : queries.getAllValues()) {
            assertEquals(FAKE_QUERY, query.getQuery());
            assertEquals(FAKE_FILTER_QUERY, query.get("fq"));
            assertEquals("content", query.get("qf"));
            assertEquals(ID, query.getFields());
            assertEquals("length desc,id asc", query.get("sort"));
        }
    }

    @Test
    void cursorMarkTemplateRejectsRestrictedRequestsOverTheResultLimit() throws Exception {
        String collection = "uniprot";
        SolrClient solrClient = mock(SolrClient.class);
        StreamerConfigProperties streamConfig = new StreamerConfigProperties();
        streamConfig.setCollection(collection);
        streamConfig.setIdFieldName(ID);
        streamConfig.setStoreMaxCountToRetrieve(1);
        CursorMarkSolrStreamTemplate template =
                CursorMarkSolrStreamTemplate.builder()
                        .solrClient(solrClient)
                        .solrRequestConverter(new SolrRequestConverter())
                        .streamConfig(streamConfig)
                        .build();
        QueryResponse response = cursorPage("*");
        response.getResults().setNumFound(2);
        when(solrClient.query(eq(collection), any(SolrQuery.class), eq(POST))).thenReturn(response);
        SolrRequest restrictedRequest =
                solrRequest.toBuilder().largeSolrStreamRestricted(true).build();

        assertThrows(ForbiddenRequestException.class, () -> template.create(restrictedRequest));

        ArgumentCaptor<SolrQuery> query = ArgumentCaptor.forClass(SolrQuery.class);
        verify(solrClient).query(eq(collection), query.capture(), eq(POST));
        assertEquals(0, query.getValue().getRows());
        assertEquals(FAKE_FILTER_QUERY, query.getValue().get("fq"));
    }

    private QueryResponse cursorPage(String nextCursor, String... ids) {
        SolrDocumentList documents = new SolrDocumentList();
        for (String id : ids) {
            SolrDocument document = new SolrDocument();
            document.setField(ID, id);
            documents.add(document);
        }
        NamedList<Object> response = new NamedList<>();
        response.add("response", documents);
        response.add("nextCursorMark", nextCursor);
        return new QueryResponse(response, null);
    }

    @Test
    void canTransformSourceStreamWithUnaryBatchSize() {
        StoreStreamer<String> storeStreamer =
                createSearchStoreStream(1, tupleStream(asList("a", "b", "c", "d", "e")));
        Stream<String> storeStream =
                storeStreamer.idsToStoreStream(solrRequest, StoreRequest.builder().build());
        List<String> results = storeStream.collect(Collectors.toList());
        assertThat(
                results,
                contains(
                        transformString("a"),
                        transformString("b"),
                        transformString("c"),
                        transformString("d"),
                        transformString("e")));
    }

    @Test
    void canTransformSourceStreamWithIntermediateBatchSize() {
        StoreStreamer<String> storeStreamer =
                createSearchStoreStream(3, tupleStream(asList("a", "b", "c", "d", "e")));
        Stream<String> storeStream =
                storeStreamer.idsToStoreStream(solrRequest, StoreRequest.builder().build());
        List<String> results = storeStream.collect(Collectors.toList());
        assertThat(
                results,
                contains(
                        transformString("a"),
                        transformString("b"),
                        transformString("c"),
                        transformString("d"),
                        transformString("e")));
    }

    @Test
    void canTransformSourceStreamWithBiggerBatchSize() {
        StoreStreamer<String> storeStreamer =
                createSearchStoreStream(4, tupleStream(asList("a", "b", "c", "d", "e")));
        Stream<String> storeStream =
                storeStreamer.idsToStoreStream(solrRequest, StoreRequest.builder().build());
        List<String> results = storeStream.collect(Collectors.toList());
        assertThat(
                results,
                contains(
                        transformString("a"),
                        transformString("b"),
                        transformString("c"),
                        transformString("d"),
                        transformString("e")));
    }

    @Test
    void canTransformSourceStreamWithBatchSizeGreaterThanSourceElements() {
        StoreStreamer<String> storeStreamer =
                createSearchStoreStream(10, tupleStream(asList("a", "b", "c", "d", "e")));
        Stream<String> storeStream =
                storeStreamer.idsToStoreStream(solrRequest, StoreRequest.builder().build());
        List<String> results = storeStream.collect(Collectors.toList());
        assertThat(
                results,
                contains(
                        transformString("a"),
                        transformString("b"),
                        transformString("c"),
                        transformString("d"),
                        transformString("e")));
    }

    @Test
    void whenStoreExceptionDuringIdStreaming_thenEnsureIOExceptionThrown() throws IOException {
        List<String> ids = asList("a", "b", "c", "d", "e");
        TupleStream tupleStream = tupleStream(ids);
        Mockito.doThrow(new IOException()).when(tupleStream).open();
        StoreStreamer<String> storeStreamer = createSearchStoreStream(1, tupleStream);

        assertThrows(
                IllegalStateException.class,
                () ->
                        storeStreamer
                                .idsToStoreStream(solrRequest, StoreRequest.builder().build())
                                .collect(Collectors.toList()));
    }

    @Test
    void whenIOExceptionDuringIdsStream() throws IOException {
        TupleStream tupleStream = tupleStream(asList("a", "b", "c", "d", "e"));
        Mockito.doThrow(new IOException()).when(tupleStream).open();
        StoreStreamer<String> storeStreamer = createSearchStoreStream(1, tupleStream);
        assertThrows(IllegalStateException.class, () -> storeStreamer.idsStream(solrRequest));
    }

    private StoreStreamer<String> createSearchStoreStream(
            int streamerBatchSize, TupleStream tupleStream) {
        TupleStreamTemplate mockTupleStreamTemplate = Mockito.mock(TupleStreamTemplate.class);
        when(mockTupleStreamTemplate.create(ArgumentMatchers.any())).thenReturn(tupleStream);

        StreamerConfigProperties streamConfig = new StreamerConfigProperties();
        streamConfig.setIdFieldName(ID);
        streamConfig.setStoreBatchSize(STORE_BATCH_SIZE);
        DocumentIdStream idStream =
                TupleStreamDocumentIdStream.builder()
                        .tupleStreamTemplate(mockTupleStreamTemplate)
                        .streamConfig(streamConfig)
                        .build();

        StoreStreamerConfig<String> storeStreamerConfig =
                StoreStreamerConfig.<String>builder()
                        .streamConfig(streamConfig)
                        .tupleStreamTemplate(mockTupleStreamTemplate)
                        .storeClient(fakeStore)
                        .storeFetchRetryPolicy(new RetryPolicy<>().withMaxRetries(3))
                        .documentIdStream(idStream)
                        .build();
        return new StoreStreamer<>(storeStreamerConfig);
    }

    private FakeDocument doc(int id) {
        FakeDocument document = new FakeDocument();
        document.id = "id-" + id;
        return document;
    }

    static String transformString(String id) {
        return id + "-transformed";
    }

    private static class FakeDocument implements Document {
        private static final long serialVersionUID = 7689868007129327083L;
        public String id;

        @Override
        public String getDocumentId() {
            return "doc" + id;
        }
    }

    private static class FakeUniProtStoreClient extends UniProtStoreClient<String> {
        private final VoldemortClient<String> client;

        FakeUniProtStoreClient(VoldemortClient<String> client) {
            super(client);
            this.client = client;
        }

        @Override
        public String getStoreName() {
            return null;
        }

        @Override
        public Optional<String> getEntry(String s) {
            return Optional.empty();
        }

        @Override
        public List<String> getEntries(Iterable<String> iterable) {
            // this simulates that the store client is used to retrieve data
            // this has NO impact on the list returned from this method
            client.getEntries(iterable);

            return StreamSupport.stream(iterable.spliterator(), false)
                    .map(StoreStreamerIT::transformString)
                    .collect(Collectors.toList());
        }

        @Override
        public Map<String, String> getEntryMap(Iterable<String> iterable) {
            return null;
        }

        @Override
        public void saveEntry(String s) {}
    }
}
