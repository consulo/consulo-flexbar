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
import consulo.ui.ex.awt.popup.AWTListPopup;
import consulo.ui.ex.popup.ListPopupStep;
import consulo.ui.ex.popup.MnemonicNavigationFilter;
import org.jspecify.annotations.Nullable;

import javax.swing.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The items of a list popup as touch keys, after an "esc" key that closes the popup.
 * Follows the speed search: only the items the list currently shows are on the bar.
 *
 * @author VISTALL
 * @since 2026-12-13
 */
final class FlexbarPopupGroup extends ActionGroup {
    private final AWTListPopup myPopup;
    private final AnAction myEscAction;
    private final Map<Object, AnAction> myItemActions = new HashMap<>();
    private volatile AnAction[] myChildren = AnAction.EMPTY_ARRAY;

    FlexbarPopupGroup(AWTListPopup popup) {
        myPopup = popup;
        myEscAction = new EscAction(popup);
    }

    /**
     * Snapshot of the visible items. Swing models are read on the EDT only, the action update may run in background.
     */
    @RequiredUIAccess
    void refresh() {
        ListModel<?> model = myPopup.getList().getModel();
        List<AnAction> children = new ArrayList<>();
        children.add(myEscAction);
        for (int i = 0; i < model.getSize(); i++) {
            Object value = model.getElementAt(i);
            children.add(myItemActions.computeIfAbsent(value, v -> new ItemAction(myPopup, v)));
        }
        myChildren = children.toArray(AnAction.EMPTY_ARRAY);
    }

    @Override
    public AnAction[] getChildren(@Nullable AnActionEvent e) {
        return myChildren;
    }

    static boolean isItem(AnAction action) {
        return action instanceof ItemAction;
    }

    private static final class EscAction extends DumbAwareAction {
        private final AWTListPopup myPopup;

        EscAction(AWTListPopup popup) {
            super(LocalizeValue.localizeTODO("esc"));
            myPopup = popup;
        }

        @Override
        @RequiredUIAccess
        public void actionPerformed(AnActionEvent e) {
            myPopup.cancel();
        }
    }

    private static final class ItemAction extends DumbAwareAction implements AnActionWithSyncUpdate {
        private final AWTListPopup myPopup;
        private final @Nullable Object myValue;

        ItemAction(AWTListPopup popup, @Nullable Object value) {
            myPopup = popup;
            myValue = value;
        }

        @Override
        @SuppressWarnings("unchecked")
        public void update(AnActionEvent e) {
            ListPopupStep<Object> step = myPopup.getListStep();
            String text = step.getTextFor(myValue);
            if (step.isMnemonicsNavigationEnabled()) {
                MnemonicNavigationFilter<Object> filter = step.getMnemonicNavigationFilter();
                int pos = filter == null ? -1 : filter.getMnemonicPos(myValue);
                if (pos != -1) {
                    text = text.substring(0, pos) + text.substring(pos + 1);
                }
            }

            Presentation presentation = e.getPresentation();
            presentation.setText(LocalizeValue.of(text));
            presentation.setIcon(step.getIconFor(myValue));
            presentation.setVisible(true);
            presentation.setEnabled(step.isSelectable(myValue));
        }

        @Override
        @RequiredUIAccess
        public void actionPerformed(AnActionEvent e) {
            JList<?> list = myPopup.getList();
            if (myValue != null) {
                list.setSelectedValue(myValue, false);
            }
            myPopup.handleSelect(true);
        }
    }
}
