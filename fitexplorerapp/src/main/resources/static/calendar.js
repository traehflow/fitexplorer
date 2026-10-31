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

function calendarDailyTotals(activities) {
  const totals = new Map();
  activities.forEach(activity => {
    if (!Number.isFinite(activity.startTime) || activity.startTime <= 0
        || !Number.isFinite(activity.distance) || activity.distance < 0) return;
    const date = new Date(activity.startTime);
    if (!Number.isFinite(date.getTime())) return;
    const key = date.getFullYear() + '-' + String(date.getMonth() + 1).padStart(2, '0')
      + '-' + String(date.getDate()).padStart(2, '0');
    totals.set(key, (totals.get(key) || 0) + activity.distance);
  });
  return totals;
}

document.addEventListener('DOMContentLoaded', function() {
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

  const legend = document.createElement('ul');
  legend.setAttribute('aria-label', 'Activity colors');
  legend.style.cssText = 'display:flex;flex-wrap:wrap;gap:0.5rem 1rem;list-style:none;padding:0;margin:1rem 0;';
  Object.values(activityStyles).forEach(style => {
    const item = document.createElement('li');
    item.style.cssText = 'display:flex;align-items:center;gap:0.375rem;';
    const swatch = document.createElement('span');
    swatch.setAttribute('aria-hidden', 'true');
    swatch.style.cssText = 'display:inline-block;width:0.875rem;height:0.875rem;border-radius:2px;';
    swatch.style.backgroundColor = style.color;
    item.append(swatch, document.createTextNode(style.label));
    legend.appendChild(item);
  });
  document.getElementById('calendar').before(legend);

  function parseUrlHash() {
      const hash = window.location.hash.substring(1);
      const [view, date] = hash.split('/');
      return { view, date };
    }

  fetch('activities/list')
    .then(response => response.json())
    .then(data => {
      const dailyTotals = calendarDailyTotals(data);

      const events = data.map(activity => {
        const style = activityStyles[activity.fitActivityType] || activityStyles.OTHER;
        return {
          id: activity.id,
          title: formatCalendarActivity(activity),
          activityTypeLabel: style.label,
          color: style.color,
          textColor: '#ffffff',
          start: moment.unix(activity.startTime / 1000).toDate(),
          end: moment.unix(activity.startTime / 1000 + activity.duration).toDate(),
          url: 'region.html?id=' + activity.id
        };
      });

      const { view, date } = parseUrlHash();

      $('#calendar').fullCalendar({
        events: events,
        eventRender: function(event, element) {
          element.attr('title', event.activityTypeLabel + ': ' + event.title);
          element.attr('aria-label', event.activityTypeLabel + ': ' + event.title);
        },
        header: {
          left: 'prev,next today',
          center: 'title',
          right: 'month,agendaWeek,agendaDay'
        },
        defaultView : view ? view : "month",
        defaultDate : date,
        viewRender: function(view, element) {
              $('#calendar').find('.fc-day-top[data-date], .fc-day-header[data-date]').each(function() {
                const cell = $(this);
                const day = cell.attr('data-date');
                const kilometers = ((dailyTotals.get(day) || 0) / 1000).toFixed(2);
                cell.find('.calendar-day-total').remove();
                $('<span>').addClass('calendar-day-total').text(kilometers + ' km')
                  .attr('title', 'Total distance on ' + day)
                  .attr('aria-label', 'Total distance on ' + day + ': ' + kilometers + ' kilometers')
                  .appendTo(cell);
              });
              // Check if the event was triggered by the back button
              const isBackButton = event && event.state === null;

              // Update the browser's history state with the current view and date
              const stateObject = {
                view: view.name,
                date: view.start.format(),
                scrollPosition: $('#calendar').scrollTop()
              };

              const existingHistory = history.state ? history.state : {};

              const combinedHistory = { ...existingHistory, ...stateObject };



              // Check if the state is not null before pushing it to history
              if (!isBackButton) {
                const title = 'Calendar View: ' + stateObject.view;
                const url = window.location.href.split('#')[0] + '#' + stateObject.view + '/' + stateObject.date;
                history.pushState(combinedHistory, title, url);
              }
          }
      });
    });
});
