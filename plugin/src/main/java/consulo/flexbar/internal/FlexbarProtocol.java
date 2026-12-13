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

import com.google.gson.Gson;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * JSON messages exchanged with the Consulo plugin inside FlexDesigner.
 * <p>
 * IDE to bar: {@code layout} (one image per placed slot) or {@code strip} (the whole Direct Draw page and the
 * x-range of every button). Bar to IDE: {@code hello} (slot widths in bar order, width of the open page or 0;
 * resend everything), {@code press} (a button was tapped).
 *
 * @author VISTALL
 * @since 2026-12-13
 */
final class FlexbarProtocol {
    static final Gson GSON = new Gson();

    static final String LAYOUT = "layout";
    static final String STRIP = "strip";
    static final String HELLO = "hello";
    static final String PRESS = "press";

    record Item(String id, int width, String image) {
    }

    record Layout(String type, String owner, List<Item> items) {
    }

    /**
     * @param image   the key as drawn on the strip, used to restore it after a touch
     * @param pressed the key while a finger is on it - Direct Draw has no press feedback of its own
     */
    record Region(String id, int x, int width, String image, String pressed) {
    }

    record Strip(String type, String owner, String image, List<Region> regions) {
    }

    record Message(@Nullable String type, @Nullable String id, @Nullable List<Integer> slots, @Nullable Integer strip) {
    }

    private FlexbarProtocol() {
    }
}
