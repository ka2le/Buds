const request=r=>new Promise((resolve,reject)=>{r.onsuccess=()=>resolve(r.result);r.onerror=()=>reject(r.error);});
const open=indexedDB.open('buds-web-v1',1);open.onupgradeneeded=()=>{open.result.createObjectStore('library');open.result.createObjectStore('audio');};const db=await request(open);
export async function get(store,key){return request(db.transaction(store).objectStore(store).get(key));}
export async function keys(store){return request(db.transaction(store).objectStore(store).getAllKeys());}
export function put(store,key,value){return new Promise((resolve,reject)=>{const tx=db.transaction(store,'readwrite');if(value===undefined)tx.objectStore(store).delete(key);else tx.objectStore(store).put(value,key);tx.oncomplete=resolve;tx.onerror=()=>reject(tx.error);tx.onabort=()=>reject(tx.error||Error('Storage write interrupted'));});}
