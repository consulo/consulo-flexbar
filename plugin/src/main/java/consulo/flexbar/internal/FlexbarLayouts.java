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

import consulo.platform.Platform;
import consulo.ui.ex.action.ActionGroup;
import consulo.ui.ex.action.ActionManager;
import consulo.ui.ex.action.AnAction;
import consulo.ui.ex.action.AnActionEvent;
import consulo.ui.ex.action.AnSeparator;
import org.jspecify.annotations.Nullable;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Touch bar groups come with modifier variants as child groups named {@code <group>_<modifiers>}, at any depth:
 * {@code TouchBarDefault} holds {@code TouchBarDefault_ctrl}, {@code TouchBarDefault_cmd.alt} and so on,
 * {@code TouchBarDebug_alt} sits inside {@code XDebugger.Touchbar.Debug}. The main layout is the group without them.
 *
 * @author VISTALL
 * @since 2026-12-13
 */
final class FlexbarLayouts {
    static final int MODIFIERS_MASK =
        InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK | InputEvent.META_DOWN_MASK;

    /**
     * @return the layout of the group for the held modifiers, or {@code null} when there is no such group
     */
    static @Nullable ActionGroup forGroup(ActionManager actionManager, String groupId, int modifiers) {
        if (!(actionManager.getAction(groupId) instanceof ActionGroup group)) {
            return null;
        }

        String prefix = groupId + "_";
        if (modifiers != 0) {
            // variants may be nested: TouchBarDebug_alt lives inside XDebugger.Touchbar.Debug.
            // Off mac _ctrl and _cmd both match Ctrl - the first one with actions wins; an empty variant
            // (TouchBarDefault_ctrl holds only a separator) would blank the bar
            ActionGroup variant = findVariant(actionManager, group, prefix, modifiers);
            if (variant != null) {
                return variant;
            }
        }
        return new WithoutVariants(actionManager, group, prefix);
    }

    private static @Nullable ActionGroup findVariant(ActionManager actionManager, ActionGroup group, String prefix, int modifiers) {
        for (AnAction child : group.getChildren(null)) {
            if (!(child instanceof ActionGroup childGroup)) {
                continue;
            }

            String childId = actionManager.getId(childGroup);
            if (childId != null && childId.startsWith(prefix)) {
                if (parseModifiers(childId.substring(prefix.length())) == modifiers && hasActions(childGroup)) {
                    return childGroup;
                }
            }
            else {
                ActionGroup nested = findVariant(actionManager, childGroup, prefix, modifiers);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static boolean hasActions(ActionGroup group) {
        for (AnAction child : group.getChildren(null)) {
            if (!(child instanceof AnSeparator)) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return the modifier mask a modifier key controls, or {@code 0} for other keys
     */
    static int modifierOf(int keyCode) {
        return switch (keyCode) {
            case KeyEvent.VK_CONTROL -> InputEvent.CTRL_DOWN_MASK;
            case KeyEvent.VK_ALT, KeyEvent.VK_ALT_GRAPH -> InputEvent.ALT_DOWN_MASK;
            case KeyEvent.VK_SHIFT -> InputEvent.SHIFT_DOWN_MASK;
            case KeyEvent.VK_META -> InputEvent.META_DOWN_MASK;
            default -> 0;
        };
    }

    private static int parseModifiers(String modifiers) {
        int mask = 0;
        for (String modifier : modifiers.split("\\.")) {
            mask |= switch (modifier.toLowerCase(Locale.ROOT)) {
                case "alt" -> InputEvent.ALT_DOWN_MASK;
                // the touch bar layouts are made for mac: Cmd there is Ctrl elsewhere (Back/Forward, breakpoints)
                case "cmd" -> Platform.current().os().isMac() ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;
                case "ctrl" -> InputEvent.CTRL_DOWN_MASK;
                case "shift" -> InputEvent.SHIFT_DOWN_MASK;
                default -> 0;
            };
        }
        return mask;
    }

    private FlexbarLayouts() {
    }

    /**
     * The main layout: the group with its modifier variants left out, at any depth.
     */
    private static final class WithoutVariants extends ActionGroup {
        private final ActionManager myActionManager;
        private final ActionGroup myGroup;
        private final String myPrefix;

        WithoutVariants(ActionManager actionManager, ActionGroup group, String prefix) {
            myActionManager = actionManager;
            myGroup = group;
            myPrefix = prefix;
        }

        @Override
        public AnAction[] getChildren(@Nullable AnActionEvent e) {
            List<AnAction> children = new ArrayList<>();
            for (AnAction child : myGroup.getChildren(e)) {
                if (child instanceof ActionGroup childGroup) {
                    String childId = myActionManager.getId(childGroup);
                    if (childId != null && childId.startsWith(myPrefix)) {
                        continue;
                    }
                    children.add(childGroup.isPopup() ? childGroup : new WithoutVariants(myActionManager, childGroup, myPrefix));
                }
                else {
                    children.add(child);
                }
            }
            return children.toArray(AnAction.EMPTY_ARRAY);
        }
    }
}
