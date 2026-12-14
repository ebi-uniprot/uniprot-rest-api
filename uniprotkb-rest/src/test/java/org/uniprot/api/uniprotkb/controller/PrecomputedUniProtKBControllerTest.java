package org.uniprot.api.uniprotkb.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;
import static org.uniprot.api.rest.output.context.MessageConverterContextFactory.Resource.UNIPROTKB;

import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.uniprot.api.common.repository.search.QueryResult;
import org.uniprot.api.rest.output.context.MessageConverterContext;
import org.uniprot.api.rest.output.context.MessageConverterContextFactory;
import org.uniprot.api.uniprotkb.common.service.precomputed.PrecomputedAnnotationSearchByProteomeRequest;
import org.uniprot.api.uniprotkb.common.service.precomputed.PrecomputedUniProtKBEntryService;
import org.uniprot.core.uniprotkb.UniProtKBEntry;

class PrecomputedUniProtKBControllerTest {
    @ParameterizedTest
    @CsvSource({
        "identity, UP000097203_predicted_annotation_for.json",
        "gzip, UP000097203_predicted_annotation_for.json.gz"
    })
    void searchByProteomeIdUsesProteomeIdInDownloadFilename(
            String encoding, String expectedFilename) {
        PrecomputedUniProtKBEntryService service = mock(PrecomputedUniProtKBEntryService.class);
        MessageConverterContextFactory<UniProtKBEntry> contextFactory =
                new MessageConverterContextFactory<>();
        contextFactory.addMessageConverterContext(
                MessageConverterContext.<UniProtKBEntry>builder()
                        .resource(UNIPROTKB)
                        .contentType(APPLICATION_JSON)
                        .build());
        PrecomputedUniProtKBController controller =
                new PrecomputedUniProtKBController(
                        mock(ApplicationEventPublisher.class), service, contextFactory, null, null);
        PrecomputedAnnotationSearchByProteomeRequest searchRequest =
                new PrecomputedAnnotationSearchByProteomeRequest();
        when(service.search(searchRequest))
                .thenReturn(
                        QueryResult.<UniProtKBEntry>builder().content(Stream.empty()).build());
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.ACCEPT, APPLICATION_JSON_VALUE);
        request.addHeader(HttpHeaders.ACCEPT_ENCODING, encoding);

        var result =
                controller.searchByProteomeId(
                        "UP000097203", searchRequest, request, new MockHttpServletResponse());

        assertEquals(
                "attachment; filename=\"" + expectedFilename + "\"",
                result.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION));
    }
}
