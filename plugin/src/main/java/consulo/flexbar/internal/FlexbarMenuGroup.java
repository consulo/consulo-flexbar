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

import consulo.localize.LocalizeValue;
import consulo.ui.annotation.RequiredUIAccess;
import consulo.ui.ex.action.*;
import consulo.ui.ex.awtUnsafe.TargetAWT;
import consulo.util.lang.StringUtil;
import org.jspecify.annotations.Nullable;

import javax.swing.*;
import java.awt.*;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * The items of an open Swing menu (context menu, gutter menu, main menu) as touch keys, after an "esc" key that closes
 * it. Menus are not touch bar aware - they are plain {@link JPopupMenu}s, found through the {@link MenuSelectionManager}.
 *
 * @author VISTALL
 * @since 2026-12-13
 */
final class FlexbarMenuGroup extends ActionGroup {
    private final AnAction[] myChildren;

    private FlexbarMenuGroup(AnAction[] children) {
        myChildren = children;
    }

    /**
     * @return the deepest open menu, or {@code null} when no menu is open
     */
    @RequiredUIAccess
    static @Nullable FlexbarMenuGroup findOpenMenu() {
        MenuElement[] path = MenuSelectionManager.defaultManager().getSelectedPath();
        JPopupMenu menu = null;
        for (MenuElement element : path) {
            if (element instanceof JPopupMenu popupMenu && popupMenu.isShowing()) {
                menu = popupMenu;
            }
        }
        if (menu == null) {
            return null;
        }

        List<AnAction> children = new ArrayList<>();
        children.add(new EscAction());
        for (Component component : menu.getComponents()) {
            if (component instanceof JMenuItem item && item.isVisible() && !StringUtil.isEmptyOrSpaces(item.getText())) {
                children.add(new ItemAction(item));
            }
        }
        return new FlexbarMenuGroup(children.toArray(AnAction.EMPTY_ARRAY));
    }

    static boolean isItem(AnAction action) {
        return action instanceof ItemAction;
    }

    @Override
    public AnAction[] getChildren(@Nullable AnActionEvent e) {
        return myChildren;
    }

    private static final class EscAction extends DumbAwareAction {
        EscAction() {
            super(LocalizeValue.localizeTODO("esc"));
        }

        @Override
        @RequiredUIAccess
        public void actionPerformed(AnActionEvent e) {
            MenuSelectionManager.defaultManager().clearSelectedPath();
        }
    }

    /**
     * Reads the menu item in background - only its text, icon and enabled state.
     */
    private static final class ItemAction extends DumbAwareAction implements AnActionWithSyncUpdate {
        private final WeakReference<JMenuItem> myItem;

        ItemAction(JMenuItem item) {
            myItem = new WeakReference<>(item);
        }

        @Override
        public void update(AnActionEvent e) {
            Presentation presentation = e.getPresentation();
            JMenuItem item = myItem.get();
            if (item == null) {
                presentation.setEnabledAndVisible(false);
                return;
            }

            presentation.setText(LocalizeValue.of(StringUtil.notNullize(item.getText())));
            Icon icon = item.getIcon();
            presentation.setIcon(icon == null ? null : TargetAWT.from(icon));
            presentation.setVisible(true);
            presentation.setEnabled(item.isEnabled());
        }

        @Override
        @RequiredUIAccess
        public void actionPerformed(AnActionEvent e) {
            JMenuItem item = myItem.get();
            if (item != null && item.isEnabled()) {
                item.doClick(0);
            }
        }
    }
}
