function addStyles(cssAssetFile){
    var link = document.createElement('link');
    link.setAttribute('rel', 'stylesheet');
    link.setAttribute('href', `https://www.ivelt.com/kfmdm/assets/${cssAssetFile}`);
    link.setAttribute('type', 'text/css');
    if (document && document.head){
        document.head.appendChild(link);
    }
}


function addJS(jsAssetFile){
   var script = document.createElement('script');
   script.setAttribute('type', 'text/javascript');
   script.setAttribute('src', `https://www.ivelt.com/kfmdm/assets/${jsAssetFile}`);
   if (document && document.head){
       document.head.appendChild(script);
   }
}

addJS('loadjs.js');
