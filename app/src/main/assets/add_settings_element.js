
function addSettings(){
    let quickLinks = document.querySelector('#quick-links') ;
    if (!quickLinks){
        return;
    }
    let list = quickLinks.querySelector('.dropdown-contents') ;
    let settingsListItem = document.createElement('li') ;
    if(list.getElementsByClassName('icon fa-gear fa-fw').length > 0){
        return;
    }


    let settings = document.createElement('a') ;
    settings.setAttribute('href', './settings') ;
    settings.setAttribute('role', 'menuitem') ;
    let settingsIcon = document.createElement('i') ;
    settingsIcon.setAttribute('class', 'icon fa-gear fa-fw') ;
    settingsTitle = document.createElement('span') ;
    settingsTitle.innerHTML = 'עפפ סעטטינגס' ;
    settings.appendChild(settingsIcon) ;
    settings.appendChild(settingsTitle) ;
    settingsListItem.appendChild(settings) ;
    list.append(settingsListItem);
}

function addCopyright(){
    if (document.getElementById('app-version-footer')) {
        return;
    }
    let copyright = document.querySelector('#page-footer .copyright');
    if (!copyright) {
        let all = document.querySelectorAll('.copyright');
        copyright = all.length ? all[all.length - 1] : null;
    }
    if (copyright){
        let div = document.createElement('div');
        div.id = 'app-version-footer';
        div.innerText = 'App by KF MDM v' + android.getVersionString();
        copyright.appendChild(div);
    }
}

addSettings();
addCopyright();