/*
 * Infomaniak Mail - Android
 * Copyright (C) 2026 Infomaniak Network SA
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */

function getTemplatePlaceholderSelector() {
    return "." + TEMPLATE_PLACEHOLDER_CLASS;
}

function createTemplatePlaceholder() {
    const placeholder = document.createElement("span");
    placeholder.className = TEMPLATE_PLACEHOLDER_CLASS;
    return placeholder;
}

// Removes every placeholder, keeping their content
function removeAllTemplatePlaceholders() {
    document.querySelectorAll(getTemplatePlaceholderSelector()).forEach((placeholder) => {
        placeholder.replaceWith(...placeholder.childNodes);
    });
}

function isRangeInsideEditor(range) {
    return getEditor().contains(range.commonAncestorContainer);
}

// Returns the first quote or signature element inside the editor, in document order
function getQuoteOrSignatureElement() {
    const selector = [
        `.${REPLY_QUOTE_CLASS_NAME}`,
        `.${FORWARD_QUOTE_CLASS_NAME}`,
        `.${SIGNATURE_CLASS_NAME}`,
        `#${LOCAL_SIGNATURE_ID}`,
    ].join(", ");
    return getEditor().querySelector(selector);
}

// Marks where the next template must be inserted:
// - wraps the selected content if there is a selection inside the editor
// - inserts an empty placeholder at the caret otherwise
// - if there is no caret in the editor, places it at the end of the body, before the quotes and signature
function placeTemplatePlaceholder() {
    removeAllTemplatePlaceholders();

    const selection = globalThis.getSelection();
    const range = selection && selection.rangeCount > 0 ? selection.getRangeAt(0) : null;

    if (range && isRangeInsideEditor(range)) {
        const placeholder = createTemplatePlaceholder();
        if (range.collapsed) {
            range.insertNode(placeholder);
        } else {
            placeholder.appendChild(range.extractContents());
            range.insertNode(placeholder);
        }
        return;
    }

    insertTemplatePlaceholderAtEndOfBody();
}

function insertTemplatePlaceholderAtEndOfBody() {
    const placeholder = createTemplatePlaceholder();
    const quoteOrSignature = getQuoteOrSignatureElement();
    if (quoteOrSignature) {
        getEditor().insertBefore(placeholder, quoteOrSignature);
    } else {
        getEditor().appendChild(placeholder);
    }
}

function insertTemplateAtPlaceholder(templateHtml) {
    let placeholder = getEditor().querySelector(getTemplatePlaceholderSelector());
    if (!placeholder) {
        insertTemplatePlaceholderAtEndOfBody();
        placeholder = getEditor().querySelector(getTemplatePlaceholderSelector());
    }

    getEditor().focus();

    const selection = globalThis.getSelection();
    const range = document.createRange();
    range.selectNode(placeholder);
    selection.removeAllRanges();
    selection.addRange(range);
    document.execCommand("insertHTML", false, templateHtml);

    removeAllTemplatePlaceholders(); // if execCommand fail
}
