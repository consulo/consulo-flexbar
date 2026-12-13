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
import consulo.ui.ex.action.AnActionEvent;
import consulo.ui.ex.action.AnActionWithSyncUpdate;
import consulo.ui.ex.action.DumbAwareAction;
import consulo.ui.ex.action.Presentation;
import consulo.util.lang.StringUtil;

import javax.swing.*;
import java.lang.ref.WeakReference;

/**
 * Wraps a dialog {@link JButton} so it can be shown on the bar like any other action.
 * The update runs in background and only reads the button state.
 *
 * @author VISTALL
 * @since 2026-12-13
 */
final class FlexbarButtonAction extends DumbAwareAction implements AnActionWithSyncUpdate {
    private final WeakReference<JButton> myButton;
    private final boolean myDefault;

    FlexbarButtonAction(JButton button, boolean isDefault) {
        myButton = new WeakReference<>(button);
        myDefault = isDefault;
    }

    boolean isDefault() {
        return myDefault;
    }

    @Override
    public void update(AnActionEvent e) {
        Presentation presentation = e.getPresentation();
        JButton button = myButton.get();
        if (button == null || !button.isShowing()) {
            presentation.setEnabledAndVisible(false);
            return;
        }

        String text = StringUtil.notNullize(button.getText());
        presentation.setText(LocalizeValue.of(StringUtil.stripHtml(text, false)));
        presentation.setVisible(true);
        presentation.setEnabled(button.isEnabled());
    }

    @Override
    @RequiredUIAccess
    public void actionPerformed(AnActionEvent e) {
        JButton button = myButton.get();
        if (button != null && button.isEnabled()) {
            button.doClick();
        }
    }
}
