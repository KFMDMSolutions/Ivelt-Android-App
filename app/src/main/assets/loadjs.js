
addJS('cf_hook.js');
if (!window.__setForumFont) {
    addJS('forum_font.js');
}
addJS('last_quote.js');
if (!document.documentURI.includes("ucp.php")) {
    addJS('add_button.js');
}
addJS('add_settings_element.js');
addJS('login.js');
addJS('bbparser2.js');
addJS('newResponseNotification.js')
addJS('quoteSelection.js')
addJS("whoLiked.js")

addStyles("appcss.css");
addStyles("whoLiked.css")
