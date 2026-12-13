# Flexbar

Consulo plugin for the [ENIAC Flexbar](https://www.eniacelec.com/) touch strip: it shows the actions of the focused
window on the bar, like a Mac Touch Bar - editor and project actions, dialog buttons, popup and menu items, the editor
search, tool windows and the debugger.

Consulo draws the whole strip and sends it to the [flexbar-consulo](https://github.com/consulo/flexbar-consulo) plugin
of FlexDesigner over a local WebSocket (`127.0.0.1:47320`, `-Dconsulo.flexbar.port` to change); taps come back the same
way. Place the "Consulo Touch Bar" key of that plugin on the bar. Its Direct Draw page needs the Flexbar in USB CDC mode.
