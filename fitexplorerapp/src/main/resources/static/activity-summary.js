function formatCalendarActivity(activity) {
  const hasDistance = Number.isFinite(activity.distance) && activity.distance >= 0;
  const distance = hasDistance ? (activity.distance / 1000).toFixed(2) + ' km' : 'Distance unavailable';
  let speed = activity.averageSpeed;
  if (!Number.isFinite(speed) || speed < 0) {
    speed = hasDistance && Number.isFinite(activity.duration) && activity.duration > 0
      ? activity.distance / activity.duration : null;
  }
  if (activity.fitActivityType === 'RUNNING') {
    if (!Number.isFinite(speed) || speed <= 0) return distance + ' · Pace unavailable';
    const seconds = Math.round(1000 / speed);
    return distance + ' · ' + Math.floor(seconds / 60) + ':' + String(seconds % 60).padStart(2, '0') + ' min/km';
  }
  return distance + ' · ' + (Number.isFinite(speed) ? (speed * 3.6).toFixed(1) + ' km/h' : 'Speed unavailable');
}

const activityStyles = {
  WALKING: { label: 'Walking', color: '#47732c' },
  RUNNING: { label: 'Running', color: '#b33d21' },
  CYCLING: { label: 'Cycling', color: '#1769aa' },
  SKI: { label: 'Ski', color: '#6546a3' },
  SWIMMING: { label: 'Swimming', color: '#007f86' },
  ROWING: { label: 'Rowing', color: '#9b3675' },
  HIKING: { label: 'Hiking', color: '#806000' },
  OTHER: { label: 'Other', color: '#555555' },
  KAYAKING: { label: 'Kayaking', color: '#92502b' },
  E_BIKING: { label: 'E-biking', color: '#28634c' }
};
