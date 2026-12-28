// Applies the "Font" setting to the open page (see ForumFont.java). Runs as the page starts loading, so
// the text doesn't first show in the phone's font. href is empty for the phone's own font.
window.__setForumFont = (href) => {
    const id = 'app-forum-font';
    const existing = document.getElementById(id);
    if (existing && existing.getAttribute('href') === href) return;
    if (existing) existing.remove();
    if (!href) return;
    const link = document.createElement('link');
    link.id = id;
    link.rel = 'stylesheet';
    link.setAttribute('href', href);
    const add = () => (document.head || document.documentElement).appendChild(link);
    if (document.documentElement) add();
    else new MutationObserver((_, observer) => {
        if (document.documentElement) { observer.disconnect(); add(); }
    }).observe(document, {childList: true});
};
window.__setForumFont(android.getForumFont());
