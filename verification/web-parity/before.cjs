const {chromium}=require('playwright');
const fs=require('fs');
(async()=>{
 const dir='E:/Codex/App UI Reference/buds/2026-12-04-parity-v1/web';fs.mkdirSync(dir,{recursive:true});
 const browser=await chromium.launch({headless:true});
 try{
 const context=await browser.newContext({viewport:{width:412,height:860}}),page=await context.newPage();
 await page.goto('http://127.0.0.1:58146/before/');await page.locator('#addToggle').waitFor();
 await page.screenshot({path:dir+'/before-empty.png'});
 await page.locator('#addToggle').click();await page.locator('#feedUrl').fill('http://127.0.0.1:58146/feed/field.xml');await page.locator('#subscribe').click();await page.getByText('Added Field Notes.',{exact:true}).waitFor();
 await page.locator('#addDone').click();await page.screenshot({path:dir+'/before-library.png'});
 await page.locator('.coverButton').click();await page.screenshot({path:dir+'/before-episodes.png'});
 await page.locator('#settingsToggle').click();await page.screenshot({path:dir+'/before-settings.png'});
 console.log('Before captures saved',dir);
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exit(1)});
