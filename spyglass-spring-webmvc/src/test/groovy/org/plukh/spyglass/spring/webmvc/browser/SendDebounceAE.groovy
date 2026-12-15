package org.plukh.spyglass.spring.webmvc.browser

import com.microsoft.playwright.Route

import java.util.function.Consumer

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat

/**
 * The in-flight Send→Cancel affordance is debounced: on click Send is disabled at once but keeps its
 * green look, and only a request still running past the debounce window greys Send to "Sending…" and
 * reveals a separate Cancel. A fast request — the common case — settles within the window and so shows
 * neither the grey morph nor a flashed Cancel, while a genuinely slow one stays cancellable.
 */
class SendDebounceAE extends SpyglassSpecBase {

    def setup() {
        open('GET-/widgets/{id}')
        param('id').locator('.control input').fill('1')
    }

    def "Cancel is debounced: Send disables but stays green until a request outlasts the window"() {
        given: 'a route held open, so the request stays in flight past the debounce'
        page.route('**/widgets/**', ({ Route route -> /* held open: never fulfilled */ } as Consumer<Route>))

        when: 'the request is sent'
        page.click('.btn-send')

        then: 'Send is disabled at once but still reads "Send" (green, not the grey ghost), and no Cancel yet'
        assertThat(page.locator('.btn-send')).isDisabled()
        page.locator('.btn-send').textContent().trim() == 'Send'
        page.locator('.btn-cancel').count() == 0

        and: 'once the request outlasts the debounce, Send greys to "Sending…" and Cancel appears'
        page.waitForSelector('.btn-cancel')
        page.locator('.btn-send').textContent().trim() == 'Sending…'
    }

    def "re-sending via #trigger keeps the previous response and panel position until replacement"() {
        given: 'a tall first response and a second request we can finish on demand'
        page.setViewportSize(1200, 400)
        Route pending = null
        int calls = 0
        def result = { String marker ->
            new Route.FulfillOptions().setContentType('text/plain').setBody(marker + ('\nline' * 80))
        }
        page.route('**/widgets/**', ({ Route route ->
            if (++calls == 1) route.fulfill(result('first result'))
            else pending = route
        } as Consumer<Route>))
        page.click('.btn-send')
        def response = page.locator('.response')
        assertThat(response).containsText('first result')
        def panel = page.locator('.main')
        page.locator(anchor).evaluate("el => el.scrollIntoView({block: 'start'})")
        def before = panel.evaluate('el => el.scrollTop')
        assert before > 0

        when:
        if (trigger == 'button') page.click('.btn-send')
        else page.keyboard().press('Control+Enter')
        page.waitForSelector('.btn-cancel')

        then:
        panel.evaluate('el => el.scrollTop') == before
        response.textContent().contains('first result')
        response.getAttribute('aria-busy') == 'true'

        when:
        pending.fulfill(result('second result'))

        then:
        assertThat(response).containsText('second result')
        response.getAttribute('aria-busy') != 'true'
        panel.evaluate('el => el.scrollTop') == before

        where:
        trigger    | anchor
        'button'   | '.btn-send'
        'shortcut' | '.response'
    }

    def "a fast request shows neither the Sending… morph nor a Cancel"() {
        given: 'a route that responds immediately, well within the debounce window'
        page.route('**/widgets/**', ({ Route route ->
            route.fulfill(new Route.FulfillOptions().setStatus(200).setContentType('application/json').setBody('{"ok":true}'))
        } as Consumer<Route>))

        when: 'the request is sent and its response renders'
        page.click('.btn-send')
        page.waitForSelector('.response')

        then: 'Cancel never appeared and Send is back to its idle, enabled "Send"'
        page.locator('.btn-cancel').count() == 0
        assertThat(page.locator('.btn-send')).isEnabled()
        page.locator('.btn-send').textContent().trim() == 'Send'
    }
}
