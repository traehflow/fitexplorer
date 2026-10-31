const map = L.map('map', { maxZoom: 19 }).setView([42.68137698993087, 23.373442506417632], 13);
L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 19,
    attribution: '© OpenStreetMap contributors'
}).addTo(map);

const status = document.getElementById('heatmap-status');
function smoothingOptions() {
    const radius = Math.min(32, 8 + Math.max(0, map.getZoom() - 12) * 4);
    return { radius, blur: Math.round(radius * 0.65) };
}
const heat = L.heatLayer([], {
    ...smoothingOptions(), minOpacity: 0.5, gradient: {0.4: 'blue', 1: 'lime'}
}).addTo(map);

let loaded = null;
let activeRequest = null;
let generation = 0;
let timer;

function displayPoints(points) {
    // Keep points in the visible world copy, including when panning across the dateline.
    const center = map.getCenter().lng;
    heat.setLatLngs(points.map(point => [point.latitude,
        point.longitude + 360 * Math.round((center - point.longitude) / 360), point.weight]));
}

function longitude(value) {
    return ((value + 180) % 360 + 360) % 360 - 180;
}

async function loadHeatmap() {
    const zoom = map.getZoom();
    const visible = map.getBounds();
    heat.setOptions(smoothingOptions());
    if (loaded && loaded.zoom === zoom && loaded.bounds.contains(visible)) {
        displayPoints(loaded.points);
        status.textContent = loaded.points.length ? '' : 'No activities in this area.';
        return;
    }

    const bounds = visible.pad(0.3);
    const allLongitudes = bounds.getEast() - bounds.getWest() >= 360;
    const params = new URLSearchParams({
        south: Math.max(-90, bounds.getSouth()), north: Math.min(90, bounds.getNorth()),
        west: allLongitudes ? -180 : longitude(bounds.getWest()),
        east: allLongitudes ? 180 : longitude(bounds.getEast()), zoom
    });
    const request = new AbortController();
    activeRequest = request;
    const version = generation;
    status.textContent = 'Loading heatmap…';
    try {
        const response = await fetch('/activities/heatmap/region?' + params, { signal: request.signal });
        if (!response.ok) throw new Error('Heatmap request failed: ' + response.status);
        const points = await response.json();
        if (version !== generation) return;
        loaded = { bounds, zoom, points };
        displayPoints(points);
        status.textContent = points.length ? '' : 'No activities in this area.';
    } catch (error) {
        if (error.name !== 'AbortError' && version === generation) {
            status.textContent = 'Unable to load heatmap. Move the map to retry.';
            console.error('Error fetching heatmap:', error);
        }
    } finally {
        if (activeRequest === request) activeRequest = null;
    }
}

function cancelPending() {
    clearTimeout(timer);
    generation++;
    if (activeRequest) activeRequest.abort();
}
map.on('movestart', cancelPending);
map.on('moveend', function() {
    cancelPending();
    timer = setTimeout(loadHeatmap, 180);
});
loadHeatmap();

let spotRequest = null;
let spotGeneration = 0;
let spotCircle = null;
map.on('popupclose', function() {
    spotGeneration++;
    if (spotRequest) spotRequest.abort();
    if (spotCircle) { spotCircle.remove(); spotCircle = null; }
});
map.on('click', function(event) {
    map.closePopup();
    const version = ++spotGeneration;
    if (spotRequest) spotRequest.abort();
    const content = document.createElement('div');
    content.className = 'heatmap-activities';
    const heading = document.createElement('strong');
    heading.textContent = 'Activities within 50 m';
    const message = document.createElement('p');
    message.setAttribute('role', 'status');
    const list = document.createElement('ul');
    list.className = 'heatmap-activity-list';
    const more = document.createElement('button');
    more.type = 'button';
    more.textContent = 'Load more';
    more.hidden = true;
    content.append(heading, message, list, more);
    const popup = L.popup({maxWidth: 340, minWidth: 230}).setLatLng(event.latlng).setContent(content).openOn(map);
    spotCircle = L.circle(event.latlng, {radius: 50, color: '#1769aa', weight: 1, fillOpacity: 0.08, interactive: false}).addTo(map);
    let offset = 0;
    async function loadActivities() {
        const request = new AbortController();
        spotRequest = request;
        more.hidden = true;
        message.textContent = 'Loading activities…';
        try {
            const params = new URLSearchParams({latitude: event.latlng.lat, longitude: longitude(event.latlng.lng), radius: 50, offset});
            const response = await fetch('/activities/heatmap/spot?' + params, {signal: request.signal});
            if (!response.ok) throw new Error('Activity lookup failed: ' + response.status);
            const result = await response.json();
            if (version !== spotGeneration) return;
            result.activities.forEach(activity => {
                const item = document.createElement('li');
                const link = document.createElement('a');
                link.href = 'region.html?id=' + activity.id;
                link.textContent = activity.name || 'Unnamed activity';
                const details = document.createElement('small');
                const type = (activity.type || 'Other').replaceAll('_', ' ').toLowerCase();
                details.textContent = new Date(activity.startTime).toLocaleDateString() + ' · ' + type;
                item.append(link, details);
                list.appendChild(item);
            });
            offset += result.activities.length;
            message.textContent = offset ? offset + ' activities' + (result.hasMore ? ' shown' : '') : 'No activities recorded within 50 m. Try clicking closer to a track.';
            more.textContent = 'Load more';
            more.hidden = !result.hasMore;
        } catch (error) {
            if (error.name !== 'AbortError' && version === spotGeneration) {
                message.textContent = 'Unable to load activities.';
                more.textContent = 'Retry';
                more.hidden = false;
            }
        } finally {
            if (version === spotGeneration) popup.update();
            if (spotRequest === request) spotRequest = null;
        }
    }
    more.addEventListener('click', loadActivities);
    loadActivities();
});
