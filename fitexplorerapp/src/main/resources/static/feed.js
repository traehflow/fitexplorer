async function showActivityFeed() {
  const feed = document.getElementById('feed');
  const status = feed.querySelector('p');
  const list = feed.querySelector('ol');
  const more = feed.querySelector('button');
  const dateFormat = new Intl.DateTimeFormat(undefined, { dateStyle: 'medium', timeStyle: 'short' });

  try {
    const response = await fetch('activities/list');
    if (!response.ok) throw new Error('HTTP ' + response.status);
    const activities = await response.json();
    const timestamp = activity => Number.isFinite(activity.startTime) && activity.startTime > 0
      ? activity.startTime : 0;
    activities.sort((a, b) => timestamp(b) - timestamp(a));
    let shown = 0;

    function showNextPage() {
      const batch = activities.slice(shown, shown + 30);
      const firstIndex = shown;
      for (const activity of batch) {
        const style = activityStyles[activity.fitActivityType] || activityStyles.OTHER;
        const item = document.createElement('li');
        const link = document.createElement('a');
        link.href = 'region.html?id=' + encodeURIComponent(activity.id);
        const type = document.createElement('strong');
        type.textContent = style.label;
        type.style.color = style.color;
        const date = document.createElement('small');
        date.textContent = timestamp(activity) ? dateFormat.format(activity.startTime) : 'Date unavailable';
        const metrics = document.createElement('span');
        const gain = activity.elevationGain;
        const elevation = Number.isFinite(gain) && gain >= 0
          ? `Elevation gain: ${Math.round(gain)} m` : 'Elevation gain unavailable';
        metrics.textContent = formatCalendarActivity(activity) + ' · ' + elevation;
        link.append(type, date, metrics);
        item.append(link);
        list.append(item);
      }
      shown += batch.length;
      more.hidden = shown === activities.length;
      status.textContent = shown ? `Showing ${shown} of ${activities.length} · Newest first` : 'No activities yet.';
      if (firstIndex) list.children[firstIndex].firstElementChild.focus();
    }

    showNextPage();
    more.addEventListener('click', showNextPage);
  } catch (error) {
    status.textContent = 'Could not load activities. Reload the page to try again.';
  }
}

showActivityFeed();
