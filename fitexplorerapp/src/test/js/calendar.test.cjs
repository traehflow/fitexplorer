const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs'),vm=require('node:vm'),path=require('node:path');
const context={document:{addEventListener(){}}};vm.createContext(context);
vm.runInContext(fs.readFileSync(path.join(__dirname,'../../main/resources/static/calendar.js'),'utf8'),context);
const label=activity=>context.formatCalendarActivity(activity);
test('calendar shows distance and running pace with correct second rounding',()=>{
 assert.equal(label({fitActivityType:'RUNNING',distance:5000,averageSpeed:1000/300}),'5.00 km · 5:00 min/km');
 assert.equal(label({fitActivityType:'RUNNING',distance:10000,averageSpeed:1000/299.9}),'10.00 km · 5:00 min/km');
});
test('calendar converts average speed to km/h for cycling and other activities',()=>{
 assert.equal(label({fitActivityType:'CYCLING',distance:25432,averageSpeed:7}),'25.43 km · 25.2 km/h');
 assert.equal(label({fitActivityType:'WALKING',distance:1000,averageSpeed:1.5}),'1.00 km · 5.4 km/h');
});
test('calendar handles missing values, zero speed, and distance-duration fallback',()=>{
 assert.equal(label({fitActivityType:'RUNNING',distance:5000,duration:1500}),'5.00 km · 5:00 min/km');
 assert.equal(label({fitActivityType:'CYCLING',distance:0,averageSpeed:0}),'0.00 km · 0.0 km/h');
 assert.equal(label({fitActivityType:'RUNNING'}),'Distance unavailable · Pace unavailable');
 assert.equal(label({fitActivityType:'OTHER',distance:-5,averageSpeed:Infinity}),'Distance unavailable · Speed unavailable');
});

test('daily totals add distances across activity types on the local start day',()=>{
 const day=new Date(2021,5,16,23,30).getTime();
 const totals=context.calendarDailyTotals([
  {startTime:day,distance:5000,fitActivityType:'RUNNING'},
  {startTime:day-3600000,distance:12345,fitActivityType:'CYCLING'},
  {startTime:new Date(2021,5,17,12).getTime(),distance:2000}
 ]);
 assert.equal(totals.get('2021-06-16'),17345);assert.equal(totals.get('2021-06-17'),2000);
});
test('daily totals ignore missing, negative, and nonfinite distances or dates',()=>{
 const startTime=new Date(2021,5,16,12).getTime();
 const totals=context.calendarDailyTotals([{startTime,distance:0},{startTime,distance:null},
  {startTime,distance:-10},{startTime,distance:Infinity},{startTime:null,distance:9000}]);
 assert.equal(totals.get('2021-06-16'),0);assert.equal(totals.size,1);
});
