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

import consulo.annotation.component.ExtensionImpl;
import consulo.disposer.Disposable;
import consulo.localize.LocalizeValue;
import consulo.ui.ex.action.ActionGroup;
import consulo.ui.ex.action.touchBar.TouchBarFacade;
import consulo.ui.ex.popup.JBPopup;
import org.jspecify.annotations.Nullable;

import javax.swing.*;
import java.awt.*;
import java.util.Collection;

/**
 * Touch bar backend for the ENIAC Flexbar, driven through the Consulo plugin inside FlexDesigner.
 *
 * @author VISTALL
 * @since 2026-12-13
 */
@ExtensionImpl
public class FlexbarTouchBarFacade implements TouchBarFacade {
    private final FlexbarController myController = new FlexbarController();

    @Override
    public String getId() {
        return "flexbar";
    }

    @Override
    public LocalizeValue getDisplayName() {
        return LocalizeValue.localizeTODO("Flexbar");
    }

    @Override
    public boolean isAvailable() {
        return FlexbarController.isAllowed();
    }

    @Override
    public boolean isEnabled() {
        return true;
    }

    @Override
    public void initialize() {
        myController.start();
    }

    @Override
    public void setButtonActions(JComponent component,
                                 Collection<? extends JButton> buttons,
                                 Collection<? extends JButton> principal,
                                 JButton defaultButton,
                                 @Nullable ActionGroup extraActions) {
        myController.setButtonActions(component, buttons, principal, defaultButton, extraActions);
    }

    @Override
    public @Nullable Disposable showWindowActions(Component contentPane) {
        return myController.showWindowActions(contentPane);
    }

    @Override
    public void onUpdateEditorHeader(Object editor, JComponent header) {
        myController.onUpdateEditorHeader(header);
    }

    @Override
    public void showPopupItems(JBPopup popup, JComponent popupComponent) {
        myController.showPopupItems(popup, popupComponent);
    }

    @Override
    public void setActions(JComponent component, @Nullable ActionGroup group) {
        myController.setActions(component, group);
    }
}
