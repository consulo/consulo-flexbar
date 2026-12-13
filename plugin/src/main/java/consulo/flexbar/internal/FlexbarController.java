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

import consulo.application.Application;
import consulo.dataContext.DataContext;
import consulo.dataContext.DataManager;
import consulo.disposer.Disposable;
import consulo.disposer.Disposer;
import consulo.execution.executor.Executor;
import consulo.logging.Logger;
import consulo.project.Project;
import consulo.project.ui.wm.ToolWindowId;
import consulo.project.ui.wm.ToolWindowManager;
import consulo.ui.ex.action.*;
import consulo.ui.ex.awt.UIUtil;
import consulo.ui.ex.awt.popup.AWTListPopup;
import consulo.ui.ex.popup.JBPopup;
import consulo.ui.ex.toolWindow.ToolWindow;
import consulo.ui.image.Image;
import consulo.util.lang.StringUtil;
import org.jspecify.annotations.Nullable;

import javax.swing.*;
import java.awt.*;
import java.awt.event.AWTEventListener;
import java.awt.event.ComponentEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.util.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Decides which actions belong on the bar for the focused component, renders them and sends them to FlexDesigner.
 * <p>
 * Context lookup: an open Swing menu (context / gutter / main menu items), a showing list popup (its items - popup
 * windows often get no focus), then from the focus owner up an
 * editor search header ({@code TouchBarEditorSearch}, covering what its parts register), a component registered via
 * {@code setActions}/{@code setButtonActions}, a dialog registered via {@code showWindowActions} (all registered
 * groups inside it), then the active tool window
 * ({@code TouchBar<ToolWindowId>}). Otherwise a dialog shows the row of its default button (or nothing), and a project
 * window shows the {@code TouchBarDefault} group. Every touch bar group switches to its {@code <group>_<modifiers>}
 * variant (e.g. {@code TouchBarDefault_ctrl}) while those modifier keys are held.
 *
 * @author VISTALL
 * @since 2026-12-13
 */
final class FlexbarController {
    private static final Logger LOG = Logger.getInstance(FlexbarController.class);

    private static final String DEFAULT_GROUP_ID = IdeActions.GROUP_TOUCHBAR + "Default";
    private static final String EDITOR_SEARCH_GROUP_ID = IdeActions.GROUP_TOUCHBAR + "EditorSearch";
    private static final String RUNNER_GROUP_ID = "RunnerActionsTouchbar";
    private static final int DEFAULT_PORT = 47320;
    private static final int TICK_MS = 300;
    // used only until the plugin reports its slots
    private static final int MAX_KEYS = 16;
    private final String myOwner = UUID.randomUUID().toString();
    private final PresentationFactory myPresentationFactory = new BasePresentationFactory();
    private final FlexbarConnection myConnection;

    // EDT-confined
    private final Map<JComponent, ActionGroup> myComponentGroups = new WeakHashMap<>();
    // components showing a touch bar group with modifier variants, by group id (editor search header)
    private final Map<JComponent, String> myComponentLayouts = new WeakHashMap<>();
    // open list popups, newest last - a popup window often does not get the focus, so it wins while it is showing
    private final Map<JComponent, FlexbarPopupGroup> myPopups = new LinkedHashMap<>();
    private final Map<Component, Boolean> myWindowRoots = new WeakHashMap<>();
    private int myModifiers;
    private boolean myHadFocus;
    private @Nullable CompletableFuture<?> myUpdate;
    private javax.swing.@Nullable Timer myTimer;

    // widths of the slots placed on the bar, in bar order; empty until the plugin says hello
    private volatile List<Integer> mySlotWidths = List.of();
    // width of the open Direct Draw page, 0 when none is open
    private volatile int myStripWidth;
    private volatile Map<String, AnAction> myKeyActions = Map.of();
    private volatile @Nullable String myLastLayout;

    private final AWTEventListener myKeyListener = event -> {
        if (event instanceof KeyEvent keyEvent) {
            int modifiers = keyEvent.getModifiersEx() & FlexbarLayouts.MODIFIERS_MASK;
            if (keyEvent.getID() == KeyEvent.KEY_RELEASED) {
                // on X11 the release of a modifier key still reports that modifier as held
                modifiers &= ~FlexbarLayouts.modifierOf(keyEvent.getKeyCode());
            }
            myModifiers = modifiers;
        }
    };

    FlexbarController() {
        int port = Integer.getInteger("consulo.flexbar.port", DEFAULT_PORT);
        myConnection = new FlexbarConnection(URI.create("ws://127.0.0.1:" + port), this::onMessage, this::resend);
    }

    static boolean isAllowed() {
        if (GraphicsEnvironment.isHeadless()) {
            return false;
        }

        String property = System.getProperty("consulo.flexbar.enabled");
        if (property != null) {
            return Boolean.parseBoolean(property);
        }
        // on mac the native touch bar wins unless flexbar is requested explicitly
        return !consulo.platform.Platform.current().os().isMac();
    }

    void start() {
        SwingUtilities.invokeLater(() -> {
            fillRunnerGroup();
            Toolkit.getDefaultToolkit().addAWTEventListener(myKeyListener, AWTEvent.KEY_EVENT_MASK);

            javax.swing.Timer timer = new javax.swing.Timer(TICK_MS, e -> tick());
            timer.start();
            myTimer = timer;
        });
        myConnection.start();
    }

    void setActions(JComponent component, @Nullable ActionGroup group) {
        if (group == null) {
            myComponentGroups.remove(component);
        }
        else {
            myComponentGroups.put(component, group);
        }
    }

    void setButtonActions(JComponent component,
                          Collection<? extends JButton> buttons,
                          Collection<? extends JButton> principal,
                          @Nullable JButton defaultButton,
                          @Nullable ActionGroup extraActions) {
        DefaultActionGroup group = new DefaultActionGroup();
        if (extraActions != null) {
            group.add(extraActions);
        }
        for (JButton button : buttons) {
            group.add(new FlexbarButtonAction(button, button == defaultButton));
        }
        for (JButton button : principal) {
            group.add(new FlexbarButtonAction(button, button == defaultButton));
        }
        myComponentGroups.put(component, group);
    }

    Disposable showWindowActions(Component contentPane) {
        myWindowRoots.put(contentPane, Boolean.TRUE);
        return () -> myWindowRoots.remove(contentPane);
    }

    void onUpdateEditorHeader(JComponent header) {
        myComponentLayouts.put(header, EDITOR_SEARCH_GROUP_ID);
    }

    void showPopupItems(JBPopup popup, JComponent popupComponent) {
        if (!(popup instanceof AWTListPopup listPopup)) {
            return;
        }

        myPopups.put(popupComponent, new FlexbarPopupGroup(listPopup));
        Disposer.register(popup, () -> myPopups.remove(popupComponent));
    }

    /**
     * The touch bar runner group is filled with the Run and Debug executors, like on mac.
     */
    private static void fillRunnerGroup() {
        ActionManager actionManager = ActionManager.getInstance();
        if (!(actionManager.getAction(RUNNER_GROUP_ID) instanceof DefaultActionGroup group) || group.getChildrenCount() > 0) {
            return;
        }

        Application.get().getExtensionPoint(Executor.class).forEach(executor -> {
            if (ToolWindowId.RUN.equals(executor.getId()) || ToolWindowId.DEBUG.equals(executor.getId())) {
                AnAction action = actionManager.getAction(executor.getId());
                if (action != null) {
                    group.add(action, actionManager);
                }
            }
        });
    }

    private void resend() {
        myLastLayout = null;
    }

    private void tick() {
        if (!myConnection.isConnected()) {
            return;
        }

        KeyboardFocusManager focusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        Window window = focusManager.getFocusedWindow();
        if (window == null) {
            // another application is active - keep the last layout, resend it when we are back
            myHadFocus = false;
            myModifiers = 0;
            return;
        }

        if (!myHadFocus) {
            myHadFocus = true;
            resend();
        }

        CompletableFuture<?> update = myUpdate;
        if (update != null && !update.isDone()) {
            return;
        }

        Component focusOwner = focusManager.getFocusOwner();
        Component context = focusOwner != null ? focusOwner : window;

        DataContext dataContext = DataManager.getInstance().getDataContext(context);
        ActionGroup group = resolveGroup(context, dataContext);

        // separators have no key - publish() skips everything without an icon or text
        myUpdate = ActionManager.getInstance()
            .expandActionGroupAsync(group, myPresentationFactory, dataContext, ActionPlaces.TOUCHBAR_GENERAL)
            .whenComplete((actions, throwable) -> {
                if (throwable != null) {
                    LOG.debug("Failed to update Flexbar actions", throwable);
                }
                else if (actions != null) {
                    publish(actions);
                }
            });
    }

    private ActionGroup resolveGroup(Component focus, DataContext dataContext) {
        FlexbarMenuGroup menuGroup = FlexbarMenuGroup.findOpenMenu();
        if (menuGroup != null) {
            return menuGroup;
        }

        FlexbarPopupGroup popupGroup = findShowingPopup();
        if (popupGroup != null) {
            popupGroup.refresh();
            return popupGroup;
        }

        ActionManager actionManager = ActionManager.getInstance();
        ActionGroup nearest = null;
        for (Component component = focus; component != null; component = component.getParent()) {
            if (component instanceof JComponent jComponent) {
                // a touch bar group of a header (editor search) covers what its parts register - e.g. the search
                // field registers only prev/next, the header group adds match case, words and regex
                String layoutId = myComponentLayouts.get(jComponent);
                ActionGroup layout = layoutId == null ? null : FlexbarLayouts.forGroup(actionManager, layoutId, myModifiers);
                if (layout != null) {
                    return layout;
                }

                if (nearest == null) {
                    nearest = myComponentGroups.get(jComponent);
                }
            }

            if (nearest == null && myWindowRoots.containsKey(component)) {
                ActionGroup windowGroup = collectWindowGroup(component);
                if (windowGroup != null) {
                    return windowGroup;
                }
            }
        }

        if (nearest != null) {
            return nearest;
        }

        ActionGroup toolWindowGroup = findToolWindowGroup(focus, dataContext, actionManager);
        if (toolWindowGroup != null) {
            return toolWindowGroup;
        }

        // project actions belong to project windows only - a dialog shows its own buttons or nothing
        Window window = focus instanceof Window w ? w : SwingUtilities.getWindowAncestor(focus);
        if (window instanceof Dialog) {
            return collectDialogButtons(window);
        }

        ActionGroup defaultGroup = FlexbarLayouts.forGroup(actionManager, DEFAULT_GROUP_ID, myModifiers);
        return defaultGroup != null ? defaultGroup : new DefaultActionGroup();
    }

    private @Nullable FlexbarPopupGroup findShowingPopup() {
        FlexbarPopupGroup showing = null;
        for (Map.Entry<JComponent, FlexbarPopupGroup> entry : myPopups.entrySet()) {
            if (entry.getKey().isShowing()) {
                showing = entry.getValue();
            }
        }
        return showing;
    }

    /**
     * {@code TouchBar<ToolWindowId>} (e.g. {@code TouchBarDebug}) while the focus is inside the active tool window.
     */
    private @Nullable ActionGroup findToolWindowGroup(Component focus, DataContext dataContext, ActionManager actionManager) {
        Project project = dataContext.getData(Project.KEY);
        if (project == null || project.isDisposed()) {
            return null;
        }

        ToolWindowManager toolWindowManager = ToolWindowManager.getInstance(project);
        String id = toolWindowManager.getActiveToolWindowId();
        ToolWindow toolWindow = id == null ? null : toolWindowManager.getToolWindow(id);
        JComponent component = toolWindow == null ? null : toolWindow.getComponent();
        if (id == null || component == null || !SwingUtilities.isDescendingFrom(focus, component)) {
            return null;
        }

        // services show running configurations - same actions as debug
        String groupId = IdeActions.GROUP_TOUCHBAR + (ToolWindowId.SERVICES.equals(id) ? ToolWindowId.DEBUG : id);
        return FlexbarLayouts.forGroup(actionManager, groupId, myModifiers);
    }

    /**
     * Buttons of a dialog that registered nothing: the row of its default button (e.g. Skip / Back / Next).
     */
    private static ActionGroup collectDialogButtons(Window dialog) {
        DefaultActionGroup group = new DefaultActionGroup();
        JRootPane rootPane = dialog instanceof RootPaneContainer container ? container.getRootPane() : null;
        JButton defaultButton = rootPane == null ? null : rootPane.getDefaultButton();
        if (defaultButton == null) {
            return group;
        }

        // the default button may sit in its own wrapper panel - widen until the row has other buttons
        Container row = defaultButton.getParent();
        List<JButton> buttons = findButtons(row);
        while (buttons.size() < 2 && row != null && row.getParent() != null && !(row instanceof JRootPane)) {
            row = row.getParent();
            buttons = findButtons(row);
        }

        for (JButton button : buttons) {
            group.add(new FlexbarButtonAction(button, button == defaultButton));
        }
        return group;
    }

    private static List<JButton> findButtons(@Nullable Container root) {
        List<JButton> buttons = new ArrayList<>();
        if (root == null) {
            return buttons;
        }
        for (Component component : UIUtil.uiTraverser(root).expandAndFilter(Component::isVisible).traverse()) {
            if (component instanceof JButton button && !StringUtil.isEmptyOrSpaces(button.getText())) {
                buttons.add(button);
            }
        }
        return buttons;
    }

    private @Nullable ActionGroup collectWindowGroup(Component root) {
        List<AnAction> groups = new ArrayList<>();
        for (Component component : UIUtil.uiTraverser(root).expandAndFilter(Component::isVisible).traverse()) {
            if (component instanceof JComponent jComponent) {
                ActionGroup group = myComponentGroups.get(jComponent);
                if (group != null) {
                    groups.add(group);
                }
            }
        }

        return groups.isEmpty() ? null : new DefaultActionGroup((String) null, groups);
    }

    private void publish(List<? extends AnAction> actions) {
        int stripWidth = myStripWidth;
        if (stripWidth > 0) {
            publishStrip(actions, stripWidth);
        }
        else {
            publishSlots(actions);
        }
    }

    private void publishStrip(List<? extends AnAction> actions, int stripWidth) {
        ActionManager actionManager = ActionManager.getInstance();

        List<String> keyIds = new ArrayList<>();
        List<AnAction> keyActionList = new ArrayList<>();
        List<BufferedImage> keys = new ArrayList<>();
        for (AnAction action : actions) {
            Presentation presentation = myPresentationFactory.getPresentation(action);
            if (!isDrawable(presentation)) {
                continue;
            }

            keys.add(renderKey(action, presentation, 0));
            keyIds.add(keyId(actionManager, action, keys.size() - 1));
            keyActionList.add(action);
        }

        List<Integer> xs = FlexbarRenderer.layoutStrip(keys, stripWidth);
        List<FlexbarProtocol.Region> regions = new ArrayList<>();
        Map<String, AnAction> keyActions = new HashMap<>();
        for (int i = 0; i < xs.size(); i++) {
            BufferedImage key = keys.get(i);
            regions.add(new FlexbarProtocol.Region(keyIds.get(i),
                xs.get(i),
                key.getWidth(),
                FlexbarRenderer.toDataUrl(FlexbarRenderer.onStrip(key)),
                FlexbarRenderer.toDataUrl(FlexbarRenderer.pressed(key))));
            keyActions.put(keyIds.get(i), keyActionList.get(i));
        }

        String image = FlexbarRenderer.toDataUrl(FlexbarRenderer.paintStrip(keys, xs, stripWidth));
        send(FlexbarProtocol.GSON.toJson(new FlexbarProtocol.Strip(FlexbarProtocol.STRIP, myOwner, image, regions)), keyActions);
    }

    private void publishSlots(List<? extends AnAction> actions) {
        ActionManager actionManager = ActionManager.getInstance();

        List<Integer> slotWidths = mySlotWidths;
        int maxKeys = slotWidths.isEmpty() ? MAX_KEYS : slotWidths.size();

        List<FlexbarProtocol.Item> items = new ArrayList<>();
        Map<String, AnAction> keyActions = new HashMap<>();
        for (AnAction action : actions) {
            if (items.size() >= maxKeys) {
                break;
            }

            Presentation presentation = myPresentationFactory.getPresentation(action);
            if (!isDrawable(presentation)) {
                continue;
            }

            int slotWidth = slotWidths.isEmpty() ? 0 : slotWidths.get(items.size());
            BufferedImage key = renderKey(action, presentation, slotWidth);

            String keyId = keyId(actionManager, action, items.size());
            items.add(new FlexbarProtocol.Item(keyId, key.getWidth(), FlexbarRenderer.toDataUrl(key)));
            keyActions.put(keyId, action);
        }

        send(FlexbarProtocol.GSON.toJson(new FlexbarProtocol.Layout(FlexbarProtocol.LAYOUT, myOwner, items)), keyActions);
    }

    /**
     * Hidden actions and actions with neither icon nor text (a combo box without a selection) get no key.
     */
    private static boolean isDrawable(Presentation presentation) {
        return presentation.isVisible() && (presentation.getIcon() != null || !presentation.getTextValue().getValue().isBlank());
    }

    private static BufferedImage renderKey(AnAction action, Presentation presentation, int fixedWidth) {
        boolean isButton = action instanceof FlexbarButtonAction;
        // texts of dialog buttons, popup and menu items are already plain - a mnemonic parse would eat
        // real underscores there (my_file.txt); action texts carry mnemonics (Toggle _Bookmark)
        boolean plainText = isButton || FlexbarPopupGroup.isItem(action) || FlexbarMenuGroup.isItem(action);
        String rawText = presentation.getTextValue().getValue();
        String text = plainText ? rawText : Presentation.NO_MNEMONIC.apply(rawText);

        // as TBItemButton.setIconFromPresentation: the disabled icon of the presentation when it has one,
        // otherwise the renderer greys the icon out
        Image icon = null;
        boolean needDisabledIcon = false;
        if (!isButton) {
            if (presentation.isEnabled()) {
                icon = presentation.getIcon();
            }
            else {
                icon = presentation.getDisabledIcon();
                if (icon == null && presentation.getIcon() != null) {
                    needDisabledIcon = true;
                    icon = presentation.getIcon();
                }
            }
        }

        boolean accent = action instanceof FlexbarButtonAction buttonAction && buttonAction.isDefault()
            || action instanceof Toggleable && Toggleable.isSelected(presentation);
        // popup items are choices between texts, a combo box shows its selection (run configuration) -
        // the icon alone is not enough there
        boolean withText = icon == null
            || plainText
            || action instanceof ComboBoxAction
            || action instanceof consulo.ui.ex.awt.action.ComboBoxAction;
        return FlexbarRenderer.renderImage(icon,
            withText ? text : null,
            presentation.isEnabled(),
            needDisabledIcon,
            accent,
            fixedWidth);
    }

    private static String keyId(ActionManager actionManager, AnAction action, int index) {
        String actionId = actionManager.getId(action);
        return index + ":" + (actionId != null ? actionId : action.getClass().getName());
    }

    private void send(String message, Map<String, AnAction> keyActions) {
        myKeyActions = keyActions;
        if (!message.equals(myLastLayout)) {
            myLastLayout = message;
            myConnection.send(message);
        }
    }

    private void onMessage(FlexbarProtocol.Message message) {
        String type = message.type();
        if (FlexbarProtocol.HELLO.equals(type)) {
            List<Integer> slots = message.slots();
            mySlotWidths = slots == null ? List.of() : List.copyOf(slots);
            Integer strip = message.strip();
            myStripWidth = strip == null ? 0 : strip;
            resend();
        }
        else if (FlexbarProtocol.PRESS.equals(type) && message.id() != null) {
            AnAction action = myKeyActions.get(message.id());
            if (action != null) {
                SwingUtilities.invokeLater(() -> perform(action));
            }
        }
    }

    private void perform(AnAction action) {
        KeyboardFocusManager focusManager = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        Component source = focusManager.getFocusOwner();
        if (source == null) {
            source = focusManager.getFocusedWindow();
        }
        if (source == null) {
            return;
        }

        InputEvent inputEvent = new KeyEvent(source, ComponentEvent.COMPONENT_FIRST, System.currentTimeMillis(), 0, 0, '\0');
        ActionManager.getInstance().tryToExecute(action, inputEvent, source, ActionPlaces.TOUCHBAR_GENERAL, true);
        // show the new state (toggles) right away
        resend();
    }
}
