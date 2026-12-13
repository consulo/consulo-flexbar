/*
 * Copyright 2013-2026 consulo.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package consulo.flexbar.internal;

import consulo.application.util.concurrent.AppExecutorUtil;
import consulo.logging.Logger;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * WebSocket client to the FlexDesigner plugin. Reconnects in the background while the plugin is not running.
 *
 * @author VISTALL
 * @since 2026-12-13
 */
final class FlexbarConnection {
    private static final Logger LOG = Logger.getInstance(FlexbarConnection.class);

    private static final long RECONNECT_DELAY_SECONDS = 3;

    private final URI myUri;
    private final Consumer<FlexbarProtocol.Message> myListener;
    private final Runnable myOnConnected;
    private final HttpClient myClient = HttpClient.newHttpClient();

    private volatile @Nullable WebSocket mySocket;
    private volatile boolean myConnecting;
    private @Nullable ScheduledFuture<?> myReconnectFuture;

    private final Object mySendLock = new Object();
    private CompletableFuture<?> mySendTail = CompletableFuture.completedFuture(null);

    FlexbarConnection(URI uri, Consumer<FlexbarProtocol.Message> listener, Runnable onConnected) {
        myUri = uri;
        myListener = listener;
        myOnConnected = onConnected;
    }

    void start() {
        myReconnectFuture = AppExecutorUtil.getAppScheduledExecutorService()
            .scheduleWithFixedDelay(this::ensureConnected, 0, RECONNECT_DELAY_SECONDS, TimeUnit.SECONDS);
    }

    void stop() {
        ScheduledFuture<?> future = myReconnectFuture;
        if (future != null) {
            future.cancel(false);
            myReconnectFuture = null;
        }

        WebSocket socket = mySocket;
        mySocket = null;
        if (socket != null) {
            socket.abort();
        }
    }

    boolean isConnected() {
        return mySocket != null;
    }

    void send(String text) {
        WebSocket socket = mySocket;
        if (socket == null) {
            return;
        }

        // WebSocket forbids a new send before the previous one completed
        synchronized (mySendLock) {
            mySendTail = mySendTail
                .handle((o, throwable) -> null)
                .thenCompose(o -> socket.sendText(text, true))
                .whenComplete((webSocket, throwable) -> {
                    if (throwable != null) {
                        LOG.debug("Flexbar send failed", throwable);
                        dropSocket(socket);
                    }
                });
        }
    }

    private void ensureConnected() {
        if (mySocket != null || myConnecting) {
            return;
        }

        myConnecting = true;
        myClient.newWebSocketBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .buildAsync(myUri, new Listener())
            .whenComplete((socket, throwable) -> {
                myConnecting = false;
                if (socket != null) {
                    LOG.info("Connected to Flexbar plugin at " + myUri);
                    mySocket = socket;
                    myOnConnected.run();
                }
            });
    }

    private void dropSocket(WebSocket socket) {
        if (mySocket == socket) {
            mySocket = null;
            LOG.info("Disconnected from Flexbar plugin");
        }
    }

    private final class Listener implements WebSocket.Listener {
        private final StringBuilder myBuffer = new StringBuilder();

        @Override
        public @Nullable CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            myBuffer.append(data);
            if (last) {
                String text = myBuffer.toString();
                myBuffer.setLength(0);
                try {
                    FlexbarProtocol.Message message = FlexbarProtocol.GSON.fromJson(text, FlexbarProtocol.Message.class);
                    if (message != null) {
                        myListener.accept(message);
                    }
                }
                catch (RuntimeException e) {
                    LOG.warn("Bad Flexbar message: " + text, e);
                }
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public @Nullable CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            dropSocket(webSocket);
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            LOG.debug("Flexbar socket error", error);
            dropSocket(webSocket);
        }
    }
}
