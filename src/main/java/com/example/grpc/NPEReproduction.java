package com.example.grpc;

import io.grpc.*;
import io.grpc.MethodDescriptor.MethodType;
import io.micrometer.core.instrument.binder.grpc.GrpcClientObservationContext;
import io.micrometer.core.instrument.binder.grpc.ObservationGrpcClientInterceptor;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;

import java.net.URI;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Reproduces NPE in DefaultGrpcClientObservationConvention#getLowCardinalityKeyValues
 * when NameResolver returns an empty authority string.
 */
public class NPEReproduction {

    static void main() throws Exception {
        IO.println("=== Starting NPE Reproduction ===%n".formatted());

        var registry = ObservationRegistry.create();
        registerHandler(registry);

        var channel = ManagedChannelBuilder
                .forTarget("test-service")
                .nameResolverFactory(new EmptyAuthorityResolverFactory())
                .intercept(new ObservationGrpcClientInterceptor(registry))
                .usePlaintext()
                .build();

        var method = MethodDescriptor.<Void, Void>newBuilder()
                .setType(MethodType.UNARY)
                .setFullMethodName("test.service/method")
                .setRequestMarshaller(new TestMarshaller())
                .setResponseMarshaller(new TestMarshaller())
                .build();

        try {
            IO.println("Making gRPC call...");
            var call = channel.newCall(method, CallOptions.DEFAULT);
            call.start(new ClientCall.Listener<>() {
                @Override
                public void onHeaders(Metadata headers) {
                    IO.println("onHeaders called");
                }

                @Override
                public void onMessage(Void message) {
                    IO.println("onMessage called");
                }

                @Override
                public void onClose(Status status, Metadata trailers) {
                    IO.println("onClose: " + status);
                }
            }, new Metadata());

            call.sendMessage(null);
            call.halfClose();
            call.request(1);

            Thread.sleep(1000);

        } catch (Exception e) {
            e.printStackTrace();
        } finally {
            channel.shutdown().awaitTermination(1, TimeUnit.SECONDS);
        }
    }

    private static void registerHandler(ObservationRegistry registry) throws Exception {
        var config = registry.observationConfig();
        var handlersField = config.getClass().getDeclaredField("observationHandlers");
        handlersField.setAccessible(true);
        @SuppressWarnings("unchecked")
        var handlers = (List<ObservationHandler<Observation.Context>>) handlersField.get(config);

        handlers.add(new ObservationHandler<>() {
            @Override
            public void onStart(Observation.Context context) {
                IO.println("  [Handler] onStart: " + context.getClass().getSimpleName());
                if (context instanceof GrpcClientObservationContext ctx) {
                    IO.println("    authority: '" + ctx.getAuthority() + "'");
                    IO.println("    peerName: " + ctx.getPeerName());
                    IO.println("    peerPort: " + ctx.getPeerPort());
                }
            }

            @Override
            public void onStop(Observation.Context context) {
                IO.println("  [Handler] onStop: " + context.getClass().getSimpleName());
                if (context instanceof GrpcClientObservationContext ctx) {
                    IO.println("    authority: '" + ctx.getAuthority() + "'");
                    IO.println("    peerName: " + ctx.getPeerName());
                    IO.println("    peerPort: " + ctx.getPeerPort());
                }
            }

            @Override
            public boolean supportsContext(Observation.Context context) {
                return true;
            }
        });

        IO.println("Handler registered, total handlers: " + handlers.size());
    }

    static final class EmptyAuthorityResolver extends NameResolver {
        @Override
        public String getServiceAuthority() {
            return "";
        }

        @Override
        public void start(Listener2 listener) {
            listener.onResult(ResolutionResult.newBuilder()
                    .setAddresses(List.of(new EquivalentAddressGroup(
                            new java.net.InetSocketAddress("localhost", 8080))))
                    .setAttributes(Attributes.EMPTY)
                    .build());
        }

        @Override
        public void shutdown() {
        }
    }

    static final class EmptyAuthorityResolverFactory extends NameResolver.Factory {
        @Override
        public NameResolver newNameResolver(URI targetUri, NameResolver.Args args) {
            return new EmptyAuthorityResolver();
        }

        @Override
        public String getDefaultScheme() {
            return "empty";
        }
    }

    record TestMarshaller() implements MethodDescriptor.Marshaller<Void> {
        @Override
        public java.io.InputStream stream(Void value) {
            return new java.io.ByteArrayInputStream(new byte[0]);
        }

        @Override
        public Void parse(java.io.InputStream stream) {
            return null;
        }
    }
}
