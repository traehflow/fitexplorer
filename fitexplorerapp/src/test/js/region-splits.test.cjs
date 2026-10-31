const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs'),vm=require('node:vm'),path=require('node:path');
const context={};vm.createContext(context);
vm.runInContext(fs.readFileSync(path.join(__dirname,'../../main/resources/static/region-splits.js'),'utf8'),context);
const splits=context.calculateKilometerSplits;
const point=(distance,timestamp)=>({distance,timestamp});
test('interpolates kilometer crossings and includes a labeled partial kilometer',()=>{
 const result=splits([point(0,1000),point(600,1180),point(1400,1420),point(2500,1750)]);
 assert.equal(result.length,3);assert.equal(result[0].seconds,300);assert.equal(result[1].seconds,300);
 assert.equal(result[2].seconds,150);assert.equal(result[2].distance,500);assert.equal(result[2].partial,true);
});
test('elapsed splits include pauses and retain zero distance samples',()=>{
 const result=splits([point(0,1000),point(500,1150),point(500,1210),point(1000,1360),point(2000,1660)]);
 assert.equal(result[0].seconds,360);assert.equal(result[1].seconds,300);assert.equal(result.length,2);
});
test('sorts samples without mutation and ignores invalid times and distance regressions',()=>{
 const data=[point(1000,1300),point(0,1000),point(null,1100),point(100,1200),point(50,1250),point(2000,1600)];
 const result=splits(data);assert.equal(result.length,2);assert.equal(result[0].seconds,300);assert.equal(data[0].timestamp,1300);
});
test('falls back to GPS distances and handles short or missing tracks',()=>{
 const result=splits([{timestamp:1000,latitude:0,longitude:0},{timestamp:1300,latitude:0,longitude:0.01}]);
 assert.equal(result.length,2);assert(result[0].seconds>269&&result[0].seconds<271);
 assert.equal(splits([]).length,0);assert.equal(splits([point(0,1000)]).length,0);
 const short=splits([point(0,1000),point(400,1120)]);assert.equal(short[0].partial,true);assert.equal(short[0].seconds,120);
});

test('cycling speed converts recorded meters per second to km/h and includes stops',()=>{
 const result=context.calculateCurrentSpeeds([point(0,1000),point(100,1010),point(100,1020),point(150,1025)]);
 assert.equal(result[0],null);assert.equal(result[1],36);assert.equal(result[2],0);assert.equal(result[3],36);
});
test('speed handles missing GPS, distance resets, and duplicate timestamps',()=>{
 const result=context.calculateCurrentSpeeds([point(100,1000),point(50,1010),point(60,1010),point(null,1020)]);
 assert.equal(result[1],null);assert.equal(result[2],null);assert.equal(result[3],null);
 const gps=context.calculateCurrentSpeeds([{timestamp:1000,latitude:0,longitude:0},{timestamp:1010,latitude:0,longitude:0.001}]);
 assert(gps[1]>39&&gps[1]<41);
});

test('speed smoothing averages ten seconds by time rather than sample count',()=>{
 const units=[point(0,1000),point(0,1001),point(0,1010),point(0,1020)];
 const result=context.smoothSpeeds(units,[null,10,30,20]);
 assert.equal(result[0],null);assert.equal(result[1],10);assert.equal(result[2],28);assert.equal(result[3],20);
});
test('speed smoothing keeps stops and gaps and restarts without earlier noise',()=>{
 const units=Array.from({length:7},(_,i)=>point(0,1000+i));
 const result=context.smoothSpeeds(units,[null,10,30,0,15,null,25]);
 assert.equal(result[2],20);assert.equal(result[3],0);assert.equal(result[4],15);assert.equal(result[5],null);assert.equal(result[6],25);
});
