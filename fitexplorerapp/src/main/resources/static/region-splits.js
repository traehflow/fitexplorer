function calculateKilometerSplits(units) {
    const samples = units.filter(unit => Number.isFinite(unit.timestamp) && unit.timestamp > 0)
        .slice().sort((a, b) => a.timestamp - b.timestamp);
    let track = samples.filter(unit => Number.isFinite(unit.distance) && unit.distance >= 0);
    if (track.length < 2 || track[track.length - 1].distance <= track[0].distance) {
        let distance = 0;
        track = samples.map((unit, index) => {
            const previous = samples[index - 1];
            if (previous && validCoordinates(previous) && validCoordinates(unit)) {
                distance += sampleDistance(previous, unit);
            }
            return {...unit, distance};
        });
    }
    if (track.length < 2) return [];
    const baseline = track[0].distance;
    const start = track[0].timestamp;
    const splits = [];
    let previous = {distance: 0, timestamp: start, movingElapsed: 0};
    let boundary = 1000;
    let splitStart = start;
    let movingSplitStart = 0;
    for (const unit of track.slice(1)) {
        const distance = unit.distance - baseline;
        if (distance < previous.distance || unit.timestamp <= previous.timestamp) continue;
        const intervalSeconds = unit.timestamp - previous.timestamp;
        const distanceGain = distance - previous.distance;
        const intervalMovingSeconds = distanceGain > 0 ? intervalSeconds : 0;
        while (distance >= boundary) {
            const fraction = (boundary - previous.distance) / distanceGain;
            const crossing = previous.timestamp + intervalSeconds * fraction;
            const movingCrossing = previous.movingElapsed + intervalMovingSeconds * fraction;
            splits.push({distance: 1000, seconds: crossing - splitStart, elapsed: crossing - start,
                movingSeconds: movingCrossing - movingSplitStart, movingElapsed: movingCrossing, partial: false});
            splitStart = crossing;
            movingSplitStart = movingCrossing;
            boundary += 1000;
        }
        previous = {distance, timestamp: unit.timestamp,
            movingElapsed: previous.movingElapsed + intervalMovingSeconds};
    }
    const remaining = previous.distance - (boundary - 1000);
    if (remaining > 0.000001) {
        splits.push({distance: remaining, seconds: previous.timestamp - splitStart,
            elapsed: previous.timestamp - start, movingSeconds: previous.movingElapsed - movingSplitStart,
            movingElapsed: previous.movingElapsed, partial: true});
    }
    return splits;
}

function validCoordinates(unit) {
    return Number.isFinite(unit.latitude) && Number.isFinite(unit.longitude)
        && Math.abs(unit.latitude) <= 90 && Math.abs(unit.longitude) <= 180;
}

function formatSplitTime(seconds) {
    const rounded = Math.round(seconds);
    return Math.floor(rounded / 60) + ':' + String(rounded % 60).padStart(2, '0');
}


function sampleDistance(previous, current) {
    const radians = value => value * Math.PI / 180;
    const a = Math.sin(radians(current.latitude - previous.latitude) / 2) ** 2
        + Math.cos(radians(previous.latitude)) * Math.cos(radians(current.latitude))
        * Math.sin(radians(current.longitude - previous.longitude) / 2) ** 2;
    return 6371000 * 2 * Math.asin(Math.sqrt(Math.min(1, a)));
}

// One estimate per sample interval; unavailable readings remain gaps in the chart.
function calculateCurrentSpeeds(units) {
    return units.map((unit, index) => {
        const previous = units[index - 1];
        if (!previous || !Number.isFinite(unit.timestamp) || !Number.isFinite(previous.timestamp)
                || unit.timestamp <= previous.timestamp) return null;
        let distance;
        if (Number.isFinite(unit.distance) && unit.distance >= 0
                && Number.isFinite(previous.distance) && previous.distance >= 0) {
            distance = unit.distance - previous.distance;
            if (distance < 0) return null;
        } else if (validCoordinates(previous) && validCoordinates(unit)) {
            distance = sampleDistance(previous, unit);
        } else {
            return null;
        }
        return distance / (unit.timestamp - previous.timestamp) * 3.6;
    });
}

function smoothSpeeds(units, speeds) {
    return speeds.map((speed, index) => {
        if (!Number.isFinite(speed)) return null;
        if (speed === 0) return 0;
        const cutoff = units[index].timestamp - 10;
        let weightedSpeed = 0;
        let duration = 0;
        for (let i = index; i > 0; i--) {
            // Restart after missing readings or stops instead of blending across them.
            if (!Number.isFinite(speeds[i]) || speeds[i] === 0) break;
            const end = units[i].timestamp;
            const start = Math.max(units[i - 1].timestamp, cutoff);
            if (end <= start) break;
            weightedSpeed += speeds[i] * (end - start);
            duration += end - start;
            if (units[i - 1].timestamp <= cutoff) break;
        }
        return duration ? weightedSpeed / duration : speed;
    });
}
