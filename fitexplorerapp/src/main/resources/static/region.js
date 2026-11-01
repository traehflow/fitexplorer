const map = L.map('map').setView([42.68137698993087, 23.373442506417632], 13);
L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
    attribution: '© OpenStreetMap contributors'
}).addTo(map);

const activityId = new URLSearchParams(window.location.search).get('id');
if (activityId) loadSimilarRoutes();
fetch('/activities/val?' + new URLSearchParams({id: activityId}), {headers: {Accept: 'application/json'}})
    .then(response => {
        if (!response.ok) throw new Error('Activity request failed: ' + response.status);
        return response.json();
    })
    .then(data => {
        const units = (data.fitUnitList || []).slice().sort((a, b) => a.timestamp - b.timestamp);
        document.getElementById('activity-name').textContent = data.activityName || 'Activity details';
        const start = data.startTime > 0 ? data.startTime : units[0]?.timestamp * 1000;
        const date = new Date(start);
        const time = document.getElementById('activity-start');
        if (Number.isFinite(date.getTime())) {
            time.dateTime = date.toISOString();
            time.textContent = new Intl.DateTimeFormat(undefined, {dateStyle: 'long', timeStyle: 'long'}).format(date);
        } else {
            time.textContent = 'Start date and time unavailable';
        }
        const coordinates = units.filter(validCoordinates).map(unit => [unit.latitude, unit.longitude]);
        if (coordinates.length) {
            const polyline = L.polyline(coordinates, {color: 'blue', weight: 5, lineJoin: 'round'}).addTo(map);
            map.fitBounds(polyline.getBounds(), {maxZoom: 17});
        }
        const splits = calculateKilometerSplits(units);
        document.getElementById('length').textContent = 'Recorded distance: '
            + (splits.reduce((sum, split) => sum + split.distance, 0) / 1000).toFixed(2) + ' km';
        if (['CYCLING', 'E_BIKING'].includes(data.fitActivityType)) {
            document.getElementById('speed-section').hidden = false;
            const speeds = smoothSpeeds(units, calculateCurrentSpeeds(units))
                .map(speed => Number.isFinite(speed) && speed > 0 ? speed : null);
            if (speeds.some(Number.isFinite)) {
                createTimeDiagram('speedChart', 'Speed (km/h)',
                    units.map((unit, index) => ({...unit, speed: speeds[index]})), 'speed');
            } else {
                document.getElementById('speed-status').textContent = 'No moving speed samples are available for this activity.';
                document.getElementById('speed-chart-container').hidden = true;
            }
        }
        createTimeDiagram('altitudeChart', 'Altitude (m)', units, 'altitude');
        createTimeDiagram('heartRateChart', 'Heart rate (bpm)', units, 'heartRate');
        showSplits(splits);
        document.getElementById('stopped-time-toggle').addEventListener('click', event => {
            const button = event.currentTarget;
            showSplits(splits, button.getAttribute('aria-pressed') !== 'true');
        });
        document.getElementById('activity-status').textContent = '';
    })
    .catch(error => {
        document.getElementById('activity-status').textContent = 'Unable to load this activity. Please refresh to try again.';
        console.error('Error fetching activity:', error);
    });

function loadSimilarRoutes() {
    const status = document.getElementById('similar-routes-status');
    fetch('/activities/' + encodeURIComponent(activityId) + '/similar-routes', {
        headers: {Accept: 'application/json'}
    })
        .then(response => {
            if (!response.ok) throw new Error('Similar route request failed');
            return response.json();
        })
        .then(analysis => {
            if (!analysis.similarActivityCount || !analysis.bestPerformance) {
                status.textContent = 'No similar routes found in your other activities.';
                return;
            }
            status.textContent = analysis.similarActivityCount + ' similar route'
                + (analysis.similarActivityCount === 1 ? '' : 's') + ' found.';
            const best = analysis.bestPerformance;
            const summary = document.getElementById('similar-routes-summary');
            summary.replaceChildren(document.createTextNode('Best performance: '
                + formatRoutePerformance(best.performanceValue, analysis.performanceMetric) + ' — '));
            summary.append(createRouteLink(best, analysis.activityType));
            summary.append(document.createTextNode(', ' + formatRouteDate(best.startedAt)
                + ' (' + best.similarityPercent + '% route match).'));
            const list = document.getElementById('similar-routes-list');
            analysis.routes.forEach(route => {
                const item = document.createElement('li');
                item.append(createRouteLink(route, analysis.activityType));
                item.append(document.createTextNode(' · ' + formatRouteDate(route.startedAt) + ' · '
                    + formatRoutePerformance(route.performanceValue, analysis.performanceMetric)
                    + ' · ' + route.similarityPercent + '% route match'));
                list.appendChild(item);
            });
            document.getElementById('similar-routes-results').hidden = false;
        })
        .catch(() => {
            status.textContent = 'Unable to compare routes right now.';
        });
}

function createRouteLink(route, activityType) {
    const link = document.createElement('a');
    link.href = 'region.html?' + new URLSearchParams({id: String(route.activityId)});
    link.textContent = route.name || activityType;
    return link;
}

function formatRoutePerformance(value, metric) {
    if (metric === 'PACE_SECONDS_PER_KILOMETER') {
        const seconds = Math.round(value);
        return Math.floor(seconds / 60) + ':' + String(seconds % 60).padStart(2, '0') + ' min/km';
    }
    return (value * 3.6).toFixed(1) + ' km/h moving';
}

function formatRouteDate(value) {
    const date = new Date(value);
    return Number.isFinite(date.getTime()) ? new Intl.DateTimeFormat(undefined, {dateStyle: 'medium'}).format(date)
        : 'Date unavailable';
}

function createTimeDiagram(id, label, units, parameter) {
    new Chart(document.getElementById(id), {
        type: 'line',
        data: {
            labels: units.map(unit => new Date(unit.timestamp * 1000).toLocaleTimeString()),
            datasets: [{label, data: units.map(unit => unit[parameter]), borderColor: '#47732c',
                borderWidth: 1, fill: false, pointRadius: 0, pointHitRadius: 8,
                ...(parameter === 'speed' ? {cubicInterpolationMode: 'monotone', tension: 0.25, spanGaps: false} : {})}]
        },
        options: {
            responsive: true, maintainAspectRatio: false,
            interaction: {mode: 'index', intersect: false},
            scales: {x: {title: {display: true, text: 'Time'}},
                y: {title: {display: true, text: label}, ...(parameter === 'speed' ? {beginAtZero: true} : {})}},
            onClick: function(event, elements) {
                const unit = elements.length ? units[elements[0].index] : null;
                if (unit && validCoordinates(unit)) map.panTo([unit.latitude, unit.longitude]);
            }
        }
    });
}

let splitsChart = null;

function showSplits(splits, includeStoppedTime = true) {
    const message = document.getElementById('splits-status');
    if (!splits.length) {
        message.textContent = 'Not enough distance and timestamp data to calculate kilometer times.';
        document.getElementById('splits-content').hidden = true;
        return;
    }
    const toggle = document.getElementById('stopped-time-toggle');
    const splitTimeKey = includeStoppedTime ? 'seconds' : 'movingSeconds';
    const totalTimeKey = includeStoppedTime ? 'elapsed' : 'movingElapsed';
    const timeLabel = includeStoppedTime ? 'Elapsed' : 'Moving';
    toggle.setAttribute('aria-pressed', String(includeStoppedTime));
    toggle.textContent = 'Stopped time: ' + (includeStoppedTime ? 'included' : 'excluded');
    toggle.disabled = false;
    document.getElementById('splits-note').textContent = includeStoppedTime
        ? 'Elapsed time includes pauses. Kilometer crossings are estimated between recorded samples. The final partial kilometer is shown separately.'
        : 'Moving time excludes intervals with no recorded distance progress. Kilometer crossings are estimated between recorded samples. The final partial kilometer is shown separately.';
    document.getElementById('splits-caption').textContent = 'Times in minutes:seconds · ' + timeLabel.toLowerCase();
    document.getElementById('splits-total-heading').textContent = 'Total ' + timeLabel.toLowerCase();
    document.getElementById('splitsChart').setAttribute('aria-label',
        timeLabel + ' minutes per kilometer; values are listed in the table below.');
    const labels = splits.map((split, index) => split.partial
        ? 'Final ' + (split.distance / 1000).toFixed(2) + ' km' : 'Km ' + (index + 1));
    const body = document.getElementById('splits-rows');
    body.replaceChildren();
    splits.forEach((split, index) => {
        const row = document.createElement('tr');
        [labels[index], formatSplitTime(split[splitTimeKey]), formatSplitTime(split[totalTimeKey])].forEach(value => {
            const cell = document.createElement('td');
            cell.textContent = value;
            row.appendChild(cell);
        });
        body.appendChild(row);
    });
    if (splitsChart) splitsChart.destroy();
    splitsChart = new Chart(document.getElementById('splitsChart'), {
        type: 'bar',
        data: {labels, datasets: [{label: timeLabel + ' minutes', data: splits.map(split => split[splitTimeKey] / 60),
            backgroundColor: splits.map(split => split.partial ? '#806000' : '#1769aa')}]},
        options: {
            responsive: true, maintainAspectRatio: false,
            plugins: {legend: {display: false}, tooltip: {callbacks: {
                label: context => timeLabel + ' time: ' + formatSplitTime(splits[context.dataIndex][splitTimeKey]) + ' (min:sec)'
            }}},
            scales: {x: {title: {display: true, text: 'Kilometer'}},
                y: {beginAtZero: true, title: {display: true, text: 'Minutes'}}}
        }
    });
}
