/*
 * Infomaniak Mail - Android
 * Copyright (C) 2023 Infomaniak Network SA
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

 function removeAllProperties() {
    const properties = [
        { name: 'position', values: ['relative', 'absolute', 'fixed', 'sticky'] },
        // { name: '-webkit-text-size-adjust', values: [] } // For iOS only, because they're based on webkit
        // { name: 'height', values: ['100%'] }
    ];
    removeCSSProperty(properties)
}

function removeCSSProperty(properties) {
    removeFromInlineStyle(properties);
    removeFromStylesheets(properties);
}

function removeFromInlineStyle(properties) {
    for (const property of properties) {
        const elementsWithInlineStyle = document.querySelectorAll(`[style*="${property.name}" i]`);
        for (const element of elementsWithInlineStyle) {
            const propertyValue = element.style[property.name];
            if (shouldRemovePropertyForGivenValue(property, propertyValue)) {
                element.style[property.name] = null;
                console.info(`[FIX_EMAIL_STYLE] Remove property ${property.name} from inline style.`);
            }
        }
    }
}

function removeFromStylesheets(properties) {
    for (let i = 0; i < document.styleSheets.length; i++) {
        const styleSheet = document.styleSheets[i];
        try {
            removePropertiesForAllCSSRules(properties, styleSheet);
        } catch (error) {
            // The stylesheet cannot be modified
        }
    }
}

// `ruleContainer` is a stylesheet or a grouping rule (@media, @supports, nested rules…) holding its own `cssRules`
function removePropertiesForAllCSSRules(properties, ruleContainer) {
    for (const rule of ruleContainer.cssRules) {
        if (rule.style) {
            for (const property of properties) {
                const propertyValue = rule.style[property.name];
                if (shouldRemovePropertyForGivenValue(property, propertyValue)) {
                    const removedValue = rule.style.removeProperty(property.name);
                    if (removedValue) {
                        console.info(`[FIX_EMAIL_STYLE] Remove property ${property.name} from style tag.`);
                    }
                }
            }
        }

        if (rule.cssRules) removePropertiesForAllCSSRules(properties, rule);
    }
}

function shouldRemovePropertyForGivenValue(property, value) {
    return property.values.length === 0 || property.values.includes(value.toLowerCase().trim())
}
