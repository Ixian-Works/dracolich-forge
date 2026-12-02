package dm.dracolich.forge.response;

import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.codec.HttpMessageWriter;
import org.springframework.http.codec.ServerCodecConfigurer;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.reactive.result.view.ViewResolver;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.function.Consumer;

/**
 * Answers a request from a filter, which runs before any controller and so past {@link DmdResponseWrapper}
 * and the controller advice. The envelope is written by the application's own codecs, the ones its
 * controllers use, so that a service reading it sees one shape wherever it came from.
 */
public final class DmdResponseWriter {

    private DmdResponseWriter() {
    }

    /** Writes the envelope with its own status. */
    public static Mono<Void> write(ServerWebExchange exchange, DmdResponse<?> body, Consumer<HttpHeaders> headers) {
        List<HttpMessageWriter<?>> writers = codecs(exchange.getApplicationContext()).getWriters();
        return ServerResponse.status(body.getHttpStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .headers(headers)
                .bodyValue(body)
                .flatMap(response -> response.writeTo(exchange, new ServerResponse.Context() {
                    @Override
                    public List<HttpMessageWriter<?>> messageWriters() {
                        return writers;
                    }

                    @Override
                    public List<ViewResolver> viewResolvers() {
                        return List.of();
                    }
                }));
    }

    /** Spring's defaults when there is no application around the exchange, as in a filter's own test. */
    private static ServerCodecConfigurer codecs(ApplicationContext context) {
        ServerCodecConfigurer configured = context == null ? null
                : context.getBeanProvider(ServerCodecConfigurer.class).getIfAvailable();
        return configured != null ? configured : ServerCodecConfigurer.create();
    }
}
