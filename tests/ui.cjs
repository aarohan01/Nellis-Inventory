const assert=require('node:assert/strict'),p=require('node:path');
const {pathToFileURL}=require('node:url');
const {chromium}=require('playwright');
(async()=>{
const browser=await chromium.launch({executablePath:process.env.CHROMIUM || undefined,args:['--no-sandbox','--disable-background-networking']});
try{
 const page=await browser.newPage({viewport:{width:390,height:844},isMobile:true,hasTouch:true});
 const errors=[];page.on('pageerror',e=>errors.push(e.message));
 await page.addInitScript(()=>{
   const item={key:"101:201",name:"Fixture sale",date:"2026-12-19",purpose:"Resale",status:"Unknown",paid:1000,sold:null,profit:null,refund:0,cost:1000};
   window.fixtureItem=item;
   window.NellisHost={
      connect(){window.editorEvent("rows",[item,{...item,key:"102:202",name:"Fixture personal",purpose:"Personal"}]);},
      open(key){window.editorEvent("edit",{...item,key,notes:"",purposes:["Resale","Personal","Exclude (friend)","Unclassified"],statuses:["Unknown","Listed","Sold","Returned","Written off"]});},
      save(key,data){window.payload=JSON.parse(data); if(window.payload.notes==="conflict"){window.editorEvent("error","Refresh the Sheet");return;}window.editorEvent("saved",[{...item,key,status:"Sold",sold:1600,profit:600}]);},
      sheet(){}
   };
 });
 await page.goto(pathToFileURL(p.resolve('app/src/main/assets/index.html')).href);
 await page.getByText("Connect Sheet").click();
 await page.getByText("Edit lot").click();
 await page.locator("#edit-status").selectOption("Sold");
 await page.locator("#edit-price").fill("16.00");
 await page.locator("#edit-notes").fill("conflict");
 await page.locator("#save").click();
 assert.equal(await page.locator("#edit-error").textContent(),"Refresh the Sheet");
 await page.locator("#close-editor").click();
 await page.getByText("Edit lot").click();
 await page.locator("#edit-status").selectOption("Sold");
 await page.locator("#edit-price").fill("16.00");
 await page.locator("#edit-notes").fill("fixture note");
 await page.evaluate(()=>window.editorEvent("rows",[window.fixtureItem]));
 assert.equal(await page.locator("#editor").evaluate(d=>d.open),true);
 assert.equal(await page.locator("#edit-notes").inputValue(),"fixture note");
 await page.evaluate(()=>window.editorEvent("refreshError","Offline fixture"));
 assert.equal(await page.locator("#edit-notes").inputValue(),"fixture note");
 assert.match(await page.locator("#source").textContent(),/Saved Sheet snapshot/);
 await page.locator("#save").click();
 assert.equal(await page.locator("#realized").textContent(),"$6.00");
 assert.equal(await page.locator("#message").textContent(),"Verified in Google Sheets.");
 assert.equal((await page.evaluate(()=>window.payload)).notes,"fixture note");
 assert.deepEqual(errors,[]);
 await page.reload();
 assert.match(await page.locator("#source").textContent(),/Saved Sheet snapshot/);
 assert.equal(await page.locator("#realized").textContent(),"$6.00");
 console.log("Phone viewport: connection screen, in-app form, conflict message, verified readback display and default resale filter passed with a mock bridge.");
}finally{await browser.close();}
})().catch(e=>{console.error(e);process.exit(1);});
