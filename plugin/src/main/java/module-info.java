import org.jspecify.annotations.NullMarked;

/**
 * Flexbar (ENIAC) touch strip support. Talks to the Consulo plugin running inside FlexDesigner over a local WebSocket.
 *
 * @author VISTALL
 * @since 2026-12-13
 */
@NullMarked
module consulo.flexbar {
    requires java.desktop;
    requires java.net.http;
    requires com.google.gson;

    requires consulo.annotation;
    requires consulo.application.api;
    requires consulo.datacontext.api;
    requires consulo.disposer.api;
    requires consulo.execution.api;
    requires consulo.localize.api;
    requires consulo.logging.api;
    requires consulo.platform.api;
    requires consulo.project.api;
    requires consulo.project.ui.api;
    requires consulo.ui.api;
    requires consulo.ui.ex.api;
    requires consulo.ui.ex.awt.api;
    requires consulo.util.lang;

    opens consulo.flexbar.internal to com.google.gson;
}
