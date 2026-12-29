// Quote a selection, with the post's own ציטיר button
//
// While words in a post are selected, that post's ציטיר button changes (its icon, its text and
// its color) to "ציטיר אנגעצייכנט", and a click on it quotes just those words where the cursor
// is in the reply box, instead of the whole post. With nothing selected it's the forum's own
// button again. Nothing pops up over the text, so it doesn't get in the way of double-clicking
// or copying. Only where there's a reply box on the page, and not for words inside a quote.
//
// Private messages too: on the page for writing one, the earlier messages under the box quote
// like posts (as do the posts under a full reply page). A message being read has no reply box,
// so its ציטיר opens the new message as usual, with only the selected part quoted.
//
// On a phone (or zoomed in) the post's buttons are in its ⋯ menu, where phpBB keeps a copy of
// each one, so the copy is marked too. Tapping ⋯ clears the selection on a touch screen, so the
// selected words are kept while that menu is being used, and quoted from what was kept.
//
// Selected words with formatting (a link, bold, a color, a smiley, a picture…) are quoted with it:
// the post's own BBCode is read from its quote page, and the selected part is cut out of it (see
// bbcodeOfSelection). Plain words are quoted as they are, without asking the forum.
//
// Runs as a content script (isolated world), controlled by the "quoteSelection" setting.

(function () {
    'use strict';
    if (!document.getElementById('page-body')) return; // not the forum, e.g. Cloudflare's check page

    const SETTING_KEY = 'quoteSelection';
    const JUMP_KEY = 'quoteJumpToReply'; // after quoting, go down to the reply box (on by default)
    const DONE_MS = 1200;
    const MARKED_ICON = 'fa-i-cursor';
    const MARKED_TEXT = 'ציטיר אנגעצייכנט';

    // The post whose quote button is marked, with what the button was before and the selection it
    // would quote: { post, iconClass, labelText, title, content, range }
    let marked = null;
    let doneUntil = 0;
    // When the marked post's ⋯ menu was last pressed (its toggle or a button in it)
    let menuPressAt = 0;
    // The selection is gone, but because the post's ⋯ menu was pressed: the mark and the selected
    // words stay until the menu is used, or something else is pressed
    let held = false;
    const MENU_PRESS_MS = 1500;
    // Where the user left the cursor in the reply box, once they clicked or typed in it: a quote goes
    // there. Kept as they go, since selecting text in the page can reset the box's own cursor
    let caret = null;
    let jumpToReply = android.isQuoteSelectionEnabled();

    // A private message being read has no reply box: its ציטיר opens a new message with the whole
    // message quoted. Then the selected part is kept for that page, which quotes only it instead
    const PM_QUOTE_KEY = 'ihPmQuoteSelection';
    const PM_QUOTE_MS = 60000;

    function isPmView() {
        return /\/ucp\.php$/.test(location.pathname) && !!document.querySelector('.post-buttons a[href*="action=quote"]');
    }

    function init() {
            const run = () => {
                if (!getTextarea() && !isPmView()) return;
                if (window.__ihQuoteSelectionStarted) return;
                window.__ihQuoteSelectionStarted = true;
                jumpToReply = true;
                usePmQuote();
                start();
            };

            if (document.readyState === 'loading') {
                document.addEventListener('DOMContentLoaded', run, { once: true });
            } else {
                run();
            }

//        if ((!getTextarea() && !isPmView()) || !chrome.storage || !chrome.storage.local) return;
//
//        chrome.storage.local.get([SETTING_KEY, JUMP_KEY], (items) => {
//            jumpToReply = items[JUMP_KEY] !== false;
//            if (items[SETTING_KEY] !== false) {
//                usePmQuote();
//                start();
//            }
//        });
    }


    // The new message's quote, cut down to the part selected in the message it came from
    function usePmQuote() {
        const textarea = getTextarea();
        let kept = null;
        try {
            kept = JSON.parse(sessionStorage.getItem(PM_QUOTE_KEY));
        } catch (e) { /* nothing kept */ }
        sessionStorage.removeItem(PM_QUOTE_KEY);
        const params = new URLSearchParams(location.search);
        if (!textarea || !kept || Date.now() - kept.at > PM_QUOTE_MS
            || params.get('action') !== 'quote' || params.get('p') !== kept.id) return;
        const open = textarea.value.match(/^\s*(\[quote[^\]]*\])/i);
        if (!open) return;
        textarea.value = `${open[1]}\n${kept.text}\n[/quote]\n\n`;
        const end = textarea.value.length;
        textarea.dispatchEvent(new Event('input', { bubbles: true }));
        if (jumpToReply) goToReply(end);
    }

    function start() {
        const textarea = getTextarea();

        if (textarea) ['mouseup', 'keyup', 'input'].forEach((type) => {
            textarea.addEventListener(type, (event) => {
                if (event.isTrusted) caret = textarea.selectionEnd;
            });
        });

        let updateTimeout;
        document.addEventListener('selectionchange', () => {
            clearTimeout(updateTimeout);
            updateTimeout = setTimeout(update, 60);
        });

        // in the capture phase, before the forum's own handlers on the button
        document.addEventListener('pointerdown', (event) => {
            if (isInMenu(event.target)) menuPressAt = Date.now();
            else leftMenu();
        }, true);
        // a key (like Escape) clears the selection without a press outside the menu
        document.addEventListener('keydown', leftMenu, true);
        document.addEventListener('mousedown', (event) => {
            // pressing the marked button (or the ⋯ menu it's in) mustn't clear the selection it's
            // about to quote
            if (getMarkedLink(event.target) || isInMenu(event.target)) event.preventDefault();
        }, true);
        document.addEventListener('click', (event) => {
            const link = getMarkedLink(event.target);
            // not while it says "צוגעלייגט": a second tap would add the same quote again
            if (!link || Date.now() < doneUntil) return;
            event.preventDefault();
            event.stopImmediatePropagation();
            const content = marked.content;
            const text = selectedText(content, marked.range);
            const selection = window.getSelection();
            const range = selection.rangeCount ? selection.getRangeAt(0).cloneRange() : null;
            const quoteHref = quotePageOf(link);
            showDone();
            selection.removeAllRanges();
            const finish = (quoted) => {
                if (!getTextarea()) {
                    // a private message being read: on to the new message, which quotes this part
                    sessionStorage.setItem(PM_QUOTE_KEY, JSON.stringify({ id: postIdOf(link), text: quoted, at: Date.now() }));
                    location.href = link.href;
                    return;
                }
                const end = addQuote(content, quoted, link);
                if (jumpToReply) {
                    closeMenu(link);
                    goToReply(end);
                }
            };
            if (range && hasFormatting(range, content)) {
                bbcodeOfSelection(quoteHref, range, content).then((bbcode) => finish(bbcode || text));
            } else {
                finish(text);
            }
        }, true);
    }

    // The ⋯ menu was left without quoting: a selection cleared from now on isn't kept for it
    function leftMenu() {
        menuPressAt = 0;
        if (held) unmark();
    }

    // The marked post's quote button (on the bar or in its ⋯ menu) that the target is in
    function getMarkedLink(target) {
        if (!marked || !(target instanceof Element)) return null;
        const link = target.closest('a');
        return link && findQuoteLinks(marked.post).includes(link) ? link : null;
    }

    // Whether the target is in the marked post's ⋯ menu (phpBB's .responsive-menu)
    function isInMenu(target) {
        if (!marked || !(target instanceof Element)) return false;
        const menu = target.closest('.post-buttons .responsive-menu');
        return !!menu && marked.post.contains(menu);
    }

    // Closes the ⋯ menu the button was clicked in, since the click doesn't reach the forum's own
    // handler that would close it
    function closeMenu(link) {
        const menu = link.closest('.dropdown-container.dropdown-visible');
        const toggle = menu && menu.querySelector(':scope > .dropdown-toggle');
        if (toggle) toggle.click();
    }

    function getTextarea() {
        return document.querySelector('#message-box textarea');
    }

    // Marks the quote button of the post the selection is in, or puts it back when there's none
    function update() {
        if (Date.now() < doneUntil) return;

        const selection = window.getSelection();
        const text = selection.toString().trim();
        const content = text && selection.rangeCount && getQuotableContent(selection);
        const post = content && content.closest('.post');
        if (!post || !findQuoteLinks(post).length) {
            // tapping ⋯ on a touch screen clears the selection: it's kept for the menu
            if (marked && (held || Date.now() - menuPressAt < MENU_PRESS_MS)) held = true;
            else unmark();
            return;
        }

        held = false;
        if (marked && marked.post !== post) unmark();
        mark(post);
        marked.content = content;
        marked.range = selection.getRangeAt(0).cloneRange();
    }

    // The selected words, only from the post the selection was started in: a selection dragged on
    // past the post (into the signature, the next post…, or up into the one before) is cut back to
    // the post first. Taken from the selection itself, which has the line breaks as they show: the
    // kept one is selected again if it's gone (on a touch screen, by tapping ⋯)
    function selectedText(content, kept) {
        const selection = window.getSelection();
        if (!selection.rangeCount || selection.isCollapsed) {
            selection.removeAllRanges();
            selection.addRange(kept);
        }
        const range = selection.getRangeAt(0);
        const startsIn = content.contains(range.startContainer), endsIn = content.contains(range.endContainer);
        if (!startsIn || !endsIn) {
            const clipped = range.cloneRange();
            if (!startsIn) {
                // from the top of the post, but after the quotes it starts with
                clipped.setStart(content, 0);
                const quotes = [...content.querySelectorAll(':scope > blockquote')]
                    .filter((quote) => clipped.comparePoint(quote, quote.childNodes.length) === 0);
                if (quotes.length) clipped.setStartAfter(quotes[quotes.length - 1]);
            }
            if (!endsIn) clipped.setEnd(content, content.childNodes.length);
            selection.removeAllRanges();
            selection.addRange(clipped);
        }
        return selection.toString().trim();
    }

    // Whether the selected words have any formatting: inside the selection, or around all of it
    // (a few words from the middle of a bold line, or of a link)
    const FORMATTING = 'a, b, strong, i, em, u, s, strike, del, ins, sup, sub, font, span[style], img, code, ul, ol, li, table';
    function hasFormatting(range, content) {
        const fragment = range.cloneContents();
        if (fragment.querySelector(FORMATTING)) return true;
        let node = range.commonAncestorContainer;
        if (node.nodeType !== Node.ELEMENT_NODE) node = node.parentElement;
        for (; node && node !== content && content.contains(node); node = node.parentElement) {
            if (node.matches(FORMATTING)) return true;
        }
        return false;
    }

    // The selected part of the post as BBCode: the post's source from its quote page (inside the
    // [quote] the forum puts around it), with the tags taken out to find the selected words in it.
    // The cut is closed where it ends inside a tag, and opened where it starts inside one. Null when
    // the page can't be read or the words aren't found (then the plain words are quoted)
    async function bbcodeOfSelection(quoteHref, range, content) {
        try {
            const response = await fetch(quoteHref);
            if (!response.ok) return null;
            const page = new DOMParser().parseFromString(await response.text(), 'text/html');
            const message = page.querySelector('#message');
            const wrapped = message && message.value;
            const inner = wrapped && wrapped.match(/^\s*\[quote[^\]]*\]\n?([\s\S]*?)\n?\[\/quote\]\s*$/i);
            if (!inner) return null;
            return cutBBCode(inner[1], range, content);
        } catch (e) {
            return null;
        }
    }

    // A tag: [b], [/b], [color=#f00], [url=…], [*]
    const TAG = /\[(\/?)([a-z*][a-z0-9_*]*)(=[^\]]*)?(?:\s[^\]]*)?\]/gi;
    // What these hold isn't shown as text (a picture, an attachment's file name)
    const HIDDEN_CONTENT = ['img', 'attachment'];

    function cutBBCode(source, range, content) {
        // the source's shown letters, without spaces, each with where it is in the source
        const letters = [];
        const where = [];
        let hiddenUntil = -1;
        let last = 0;
        const addText = (from, to) => {
            for (let i = from; i < to; i++) {
                if (i < hiddenUntil || /\s/.test(source[i])) continue;
                letters.push(source[i]);
                where.push(i);
            }
        };
        TAG.lastIndex = 0;
        let match;
        while ((match = TAG.exec(source))) {
            addText(last, match.index);
            last = TAG.lastIndex;
            const name = match[2].toLowerCase();
            if (!match[1] && HIDDEN_CONTENT.includes(name)) {
                const close = source.toLowerCase().indexOf(`[/${name}]`, last);
                if (close !== -1) hiddenUntil = close;
            }
        }
        addText(last, source.length);
        const sourceText = letters.join('');

        // the selected letters, smileys as their code (their picture's alt), pictures left out
        const fragment = range.cloneContents();
        fragment.querySelectorAll('img').forEach((img) => {
            img.replaceWith(img.classList.contains('smilies') ? img.getAttribute('alt') || '' : '');
        });
        const selected = fragment.textContent.replace(/\s+/g, '');
        if (!selected) return null;

        // where it is: when the words are in the post more than once, the place nearest to where the
        // selection starts in the post
        const before = document.createRange();
        before.setStart(content, 0);
        before.setEnd(range.startContainer, range.startOffset);
        const expected = before.toString().replace(/\s+/g, '').length;
        let at = -1;
        for (let i = sourceText.indexOf(selected); i !== -1; i = sourceText.indexOf(selected, i + 1)) {
            if (at === -1 || Math.abs(i - expected) < Math.abs(at - expected)) at = i;
        }
        if (at === -1) return null;

        let from = where[at];
        let to = where[at + selected.length - 1] + 1;
        // a picture or attachment that ends the selection: up to its closing tag
        const hidden = source.slice(to).match(/^\s*\[(img|attachment)[^\]]*\][\s\S]*?\[\/\1\]/i);
        if (hidden && range.cloneContents().querySelector('img:not(.smilies)')) to += hidden[0].length;

        // the tags open where the cut starts, and those still open where it ends
        const open = [];
        const track = (text, offset) => {
            TAG.lastIndex = 0;
            let tag;
            while ((tag = TAG.exec(text))) {
                const name = tag[2].toLowerCase();
                if (name === '*') continue;
                if (!tag[1]) {
                    open.push({ name, tag: tag[0] });
                } else {
                    const index = open.map((item) => item.name).lastIndexOf(name);
                    if (index !== -1) open.splice(index);
                }
            }
        };
        track(source.slice(0, from));
        const openAtStart = open.map((item) => item.tag).join('');
        track(source.slice(from, to));
        const closing = open.slice().reverse().map((item) => `[/${item.name}]`).join('');
        return (openAtStart + source.slice(from, to) + closing).trim();
    }

    // The forum's own ציטיר buttons of the post (not the extension's "ציטיר לעצטע", which has
    // "last"): the one on the bar, and phpBB's copy of it in the ⋯ menu. A private message's goes
    // to "action=quote", and the earlier posts or messages under a reply box quote with addquote()
    const QUOTE_LINKS = '.post-buttons a[href*="mode=quote"], .post-buttons a[href*="action=quote"], .post-buttons a[onclick*="addquote("]';
    function findQuoteLinks(post) {
        return [...post.querySelectorAll(QUOTE_LINKS)]
            .filter((link) => !link.querySelector('.last'));
    }

    // The post's or message's number, from its quote button (those under a reply box have no id)
    function postIdOf(link) {
        const href = link.getAttribute('href') || '';
        const fromHref = href.includes('quote') ? new URL(href, location.href).searchParams.get('p') : null;
        const fromClick = (link.getAttribute('onclick') || '').match(/addquote\(\s*(\d+)/);
        return fromHref || (fromClick && fromClick[1]) || '';
    }

    // The page with the post's own BBCode quoted (see bbcodeOfSelection)
    function quotePageOf(link) {
        const href = link.getAttribute('href') || '';
        if (href.includes('quote')) return href;
        const id = postIdOf(link);
        return /\/ucp\.php$/.test(location.pathname)
            ? `./ucp.php?i=pm&mode=compose&action=quote&p=${id}`
            : `./posting.php?mode=quote&p=${id}`;
    }

    // Marks all of the post's quote buttons (again each time, so a copy made since is marked too)
    function mark(post) {
        if (!marked) {
            const link = findQuoteLinks(post)[0];
            const icon = link.querySelector('i.icon');
            const label = link.querySelector('span');
            marked = {
                post,
                iconClass: icon ? icon.className : '',
                labelText: label ? label.textContent : '',
                title: link.getAttribute('title')
            };
        }
        setLinks(`icon ${MARKED_ICON} fa-fw`, MARKED_TEXT, MARKED_TEXT, true);
    }

    function unmark() {
        held = false;
        if (!marked) return;
        const { iconClass, labelText, title } = marked;
        setLinks(iconClass, labelText, title, false);
        marked = null;
    }

    function setLinks(iconClass, labelText, title, isMarked) {
        findQuoteLinks(marked.post).forEach((link) => {
            const icon = link.querySelector('i.icon');
            const label = link.querySelector('span');
            // only what differs: this runs on every selection change while dragging
            if (icon && icon.className !== iconClass) icon.className = iconClass;
            if (label && label.textContent !== labelText) label.textContent = labelText;
            if (link.getAttribute('title') !== title) {
                if (title === null) link.removeAttribute('title');
                else link.setAttribute('title', title);
            }
            link.classList.toggle('ih-quote-marked', isMarked);
        });
    }

    // "צוגעלייגט ✓" on the button for a moment, then it's the forum's own button again
    function showDone() {
        if (!marked) return;
        held = false;
        doneUntil = Date.now() + DONE_MS;
        setLinks('icon fa-check fa-fw', 'צוגעלייגט', 'צוגעלייגט', true);
        setTimeout(() => {
            doneUntil = 0;
            unmark();
            update();
        }, DONE_MS);
    }

    // The post the selection was started in (its anchor, which is the end when dragged upwards)
    function getQuotableContent(selection) {
        const start = selection.anchorNode;
        const element = start.nodeType === Node.ELEMENT_NODE ? start : start.parentElement;
        if (element.closest('blockquote') || element.closest('#preview')) return null;
        return element.closest('.postbody .content');
    }

    function getPostId(content) {
        for (let node = content; node; node = node.parentElement) {
            const match = node.id.match(/\d+$/);
            if (match) return match[0];
        }
        return '';
    }

    function addQuote(content, text, link) {
        const post = content.closest('.post') || content;
        const postId = getPostId(content) || postIdOf(link);
        // a private message is quoted by its message number
        const idName = /\/ucp\.php$/.test(location.pathname) ? 'msg_id' : 'post_id';
        const usernameElm = post.querySelector('.username, .username-coloured');
        const username = usernameElm ? usernameElm.textContent.trim() : '';
        const userId = usernameElm && usernameElm.href ? new URL(usernameElm.href).searchParams.get('u') || '' : '';
        const timeElm = post.querySelector('time');
        const time = timeElm ? Date.parse(timeElm.dateTime) / 1000 : '';

        // The topic review under the reply box shows the date as plain text, without a <time>:
        // what isn't known is left out rather than written empty
        const attributes = [`user_id=${userId}`, `time=${time}`, `${idName}=${postId}`].filter((a) => !a.endsWith('='));
        const quote = `[quote="${username}" ${attributes.join(' ')}]\n${text}\n[/quote]`;

        // Where the cursor was in the text, or else after the quotes already on top. On a line of its
        // own with an empty line after it, as the forum's own quote button leaves it, and the cursor
        // goes on the line after that
        const textarea = getTextarea();
        const at = caret !== null ? Math.min(caret, textarea.value.length) : endOfQuotesOnTop(textarea.value);
        const before = textarea.value.slice(0, at);
        const after = textarea.value.slice(at);
        const lead = before && !before.endsWith('\n') ? '\n' : '';
        const trail = '\n\n'.slice(after.match(/^\n{0,2}/)[0].length);
        textarea.setRangeText(lead + quote + trail, at, at, 'end');
        const cursor = at + lead.length + quote.length + 2;
        if (caret !== null) caret = cursor;
        textarea.dispatchEvent(new Event('input', { bubbles: true }));
        return cursor;
    }

    // Down to the reply box, ready to type under the quote that was just added
    // (the "quoteJumpToReply" setting)
    function goToReply(at) {
        const textarea = getTextarea();
        textarea.focus({ preventScroll: true });
        textarea.setSelectionRange(at, at);
        caret = at;
        textarea.scrollIntoView({ behavior: 'smooth', block: 'center' });
    }

    function endOfQuotesOnTop(text) {
        const tag = /\[(\/?)quote\b[^\]]*\]/gi;
        let end = 0;
        let depth = 0;
        let match;

        while ((match = tag.exec(text))) {
            const closing = match[1] === '/';
            if (depth === 0 && (closing || text.slice(end, match.index).trim()))
                break;

            depth += closing ? -1 : 1;
            if (depth === 0)
                end = tag.lastIndex;
        }

        return end;
    }

    init();
})();
