const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const source = fs.readFileSync(path.join(__dirname, '../../main/resources/static/heatmap.js'), 'utf8');

function bounds(south, north, west, east) {
    return {
        getSouth: () => south, getNorth: () => north, getWest: () => west, getEast: () => east,
        pad: ratio => bounds(south - (north-south)*ratio, north + (north-south)*ratio,
            west - (east-west)*ratio, east + (east-west)*ratio),
        contains: other => south <= other.getSouth() && north >= other.getNorth()
            && west <= other.getWest() && east >= other.getEast()
    };
}
function setup() {
    const state = { zoom: 13, bounds: bounds(42, 43, 23, 24), center: 23.5, requests: [], status: {}, points: [] };
    const handlers = {};
    function element() {
        return { children: [], textContent: '', hidden: false, listeners: {}, setAttribute() {},
            append(...items) { this.children.push(...items); }, appendChild(item) { this.children.push(item); },
            addEventListener(name, fn) { this.listeners[name] = fn; } };
    }
    const popup = {setLatLng() {return this;},setContent(content) {this.content=content;return this;},
        openOn() {state.popup=this;return this;},update() {}};
    let timer;
    const map = { closePopup() { if (state.popup) {handlers.popupclose();state.popup=null;} }, setView() { return this; }, getZoom: () => state.zoom,
        getBounds: () => state.bounds, getCenter: () => ({lng: state.center}), on: (name, fn) => handlers[name] = fn };
    const layer = { addTo() { return this; }, setOptions() {}, setLatLngs: points => state.points = points };
    vm.runInNewContext(source, {
        L: {popup: () => ({...popup}), circle: () => ({addTo() {return this;},remove() {}}), map: () => map, tileLayer: () => ({addTo() {}}), heatLayer: () => layer},
        document: {getElementById: () => state.status, createElement: element}, URLSearchParams, AbortController,
        setTimeout: fn => timer = fn, clearTimeout: () => timer = null, console: {error() {}},
        fetch: (url, options) => new Promise((resolve, reject) => state.requests.push({
            url, signal: options.signal, reject, complete: (points, ok = true) => resolve({ok, status: 500, json: async () => points})
        }))
    });
    state.click = (lat, lng) => handlers.click({latlng:{lat,lng}});
    state.close = () => map.closePopup();
    state.move = (next, zoom = state.zoom) => {
        handlers.movestart(); state.bounds = next; state.zoom = zoom; handlers.moveend();
        if (timer) { const fn = timer; timer = null; fn(); }
    };
    return state;
}
const settle = () => new Promise(resolve => setImmediate(resolve));
const sample = [{latitude: 42.5, longitude: 23.5, weight: 4}];

test('loads padded bounds, reuses nearby data, and reloads at finer zoom', async () => {
    const s = setup();
    let params = new URL(s.requests[0].url, 'http://localhost').searchParams;
    assert.equal(Number(params.get('south')), 41.7);
    assert.equal(Number(params.get('north')), 43.3);
    assert.equal(Number(params.get('zoom')), 13);
    s.requests[0].complete(sample); await settle();
    assert.equal(s.points[0][2], 4);
    s.move(bounds(42.1,43.1,23.1,24.1)); await settle();
    assert.equal(s.requests.length, 1);
    s.move(bounds(42.1,43.1,23.1,24.1), 17);
    assert.equal(s.requests.length, 2);
    assert.equal(new URL(s.requests[1].url, 'http://localhost').searchParams.get('zoom'), '17');
});

test('cancels obsolete requests and ignores their late responses', async () => {
    const s = setup();
    s.move(bounds(40,41,20,21));
    assert(s.requests[0].signal.aborted);
    s.requests[1].complete([{latitude:40.5,longitude:20.5,weight:2}]); await settle();
    s.requests[0].complete(sample); await settle();
    assert.equal(s.points[0][0], 40.5);
});

test('empty regions clear old points and failed requests can be retried', async () => {
    const s = setup(); s.requests[0].complete(sample); await settle();
    s.move(bounds(0,1,0,1)); s.requests[1].complete([]); await settle();
    assert.equal(s.points.length, 0); assert.match(s.status.textContent, /No activities/);
    s.move(bounds(2,3,2,3)); s.requests[2].complete([], false); await settle();
    assert.match(s.status.textContent, /Unable to load/);
    s.move(bounds(2,3,2,3)); assert.equal(s.requests.length, 4);
});

test('normalizes dateline bounds and places points in the visible world copy', async () => {
    const s = setup(); s.center = 181;
    s.move(bounds(-1,1,179,183));
    const p = new URL(s.requests[1].url, 'http://localhost').searchParams;
    assert(Number(p.get('west')) > Number(p.get('east')));
    s.requests[1].complete([{latitude:0,longitude:-179,weight:1}]); await settle();
    assert.equal(s.points[0][1], 181);
});


test('spot popup safely renders activities and loads subsequent pages', async () => {
    const s = setup(); s.requests[0].complete(sample); await settle();
    s.click(42.5,23.5);
    assert.match(s.requests[1].url, /heatmap\/spot/);
    s.requests[1].complete({activities:[{id:7,name:'<script>test</script>',type:'E_BIKING',startTime:1700000000000}],hasMore:true});
    await settle();
    const [, message, list, more] = s.popup.content.children;
    assert.equal(list.children[0].children[0].textContent,'<script>test</script>');
    assert.equal(list.children[0].children[0].href,'region.html?id=7');
    assert.equal(more.hidden,false);
    more.listeners.click();
    assert.equal(new URL(s.requests[2].url,'http://localhost').searchParams.get('offset'),'1');
    s.requests[2].complete({activities:[{id:8,name:'Next',startTime:1700000000000}],hasMore:false});await settle();
    assert.equal(list.children.length,2);assert.equal(more.hidden,true);assert.match(message.textContent,/2 activities/);
});

test('new clicks and closing the popup cancel stale activity lookups', async () => {
    const s = setup();s.click(1,2);const old=s.popup;
    s.click(3,4);assert(s.requests[1].signal.aborted);
    s.requests[1].complete({activities:[{id:1,name:'Stale'}],hasMore:false});await settle();
    assert.equal(old.content.children[2].children.length,0);
    s.requests[2].complete({activities:[],hasMore:false});await settle();
    assert.match(s.popup.content.children[1].textContent,/No activities/);
    s.click(5,6);s.close();assert(s.requests[3].signal.aborted);
});
