// Run after building frontend. The browser only receives local assets and synthetic responses.
const { chromium } = require('playwright');
const { join, resolve, sep } = require('node:path');
const assert = require('node:assert/strict');

const dist = resolve(__dirname, '../../frontend/dist');
const output = resolve(__dirname, '../test-results/ui-layout');
const origin = 'http://127.0.0.1:5189';
const patients = Array.from({length: 24}, (_, n) => ({
  id: 90001 + n, fullName: ['Коваль Марія Іванівна','Тестовий-Довгопрізвищний Олександр Володимирович','Бондар Іван Петрович'][n%3],
  room: String(301+n), bed: String(1+n%3), doctorName: 'Лікар Тестовий С. М.',
  departmentId: 19, patientStatus: ['PRG','MOV','PLN'][n%3]
}));
const episodes = patients.map(p => ({
  id: p.id, patientId: p.id, patientName: p.fullName, status:'ACTIVE', ward:p.room, bedNumber:p.bed,
  admissionDiagnosis: p.id%2 ? 'Синтетичний запис для перевірки перенесення довгого тексту' : 'Тестовий запис',
  admissionDate:'2026-03-01'
}));
const work = patients.map(p => ({
  id: String(p.id), instanceId: String(p.id), patientPib:p.fullName, status:'IN_PROGRESS',
  currentStageName:'Підготовка виробу', currentStepName:'Контроль параметрів', templateName:'Тестовий шаблон',
  prosthetistFullName: p.doctorName, attentionFlags:[], updatedAt:'2026-03-01', activeSeconds:120, idleSeconds:90
}));
const fixtures = {
  '/users/me/permissions':['MODULE_ICU_ACCESS','PATIENT_VIEW','MODULE_ADMIN_ACCESS','MODULE_PROSTHETICS_ACCESS',
    'MODULE_MEDICATION_ACCESS','MODULE_HANDOVER_ACCESS','PROSTHETICS_PRODUCTION_VIEW','EQUIPMENT_CHECK'],
  '/episodes': episodes, '/patients':patients, '/prescriptions':[],
  '/handovers/departments':[{id:'test',misDepartmentId:19,name:'Хірургія'}],
  '/handovers/departments/test/ppr':{canChangePpr:true,states:[]},
  '/admin/users': patients.map(p => ({id:p.id,fullName:p.fullName,login:'test'+p.id,role:'DOCTOR'})),
  '/admin/stats': {}, '/admin/permissions': {roles:['DOCTOR','NURSE','ADMINISTRATOR'], grants:{},
    permissions:[{code:'PATIENT_VIEW',label:'Перегляд інформації про пацієнта',category:'Клініка',description:'Тестовий опис операції для перевірки довгих підписів'}]},
  '/prosthesis-manufacturing/instances/page': {content:work,totalPages:1,totalElements:work.length},
  '/prosthesis-manufacturing/production': {content:work,totalPages:1,totalElements:work.length},
  '/prosthesis-manufacturing/production/summary': {
    inWork:24,active:20,paused:4,completed:35,failed:1,brakItems:2,reworkItems:3,avgActiveSeconds:90,avgElapsedSeconds:7200
  },
  '/patients/90001': patients[0], '/episodes/test': {...episodes[0],id:'test'},
  '/episodes/test/clinical-days': [{id:'day',episodeId:'test',dayNumber:1,status:'OPEN',
    startDateTime:'2026-03-01T09:00:00',endDateTime:'2026-03-02T09:00:00'}],
  '/clinical-days/day/hourly-records': [], '/clinical-days/day/orders': [], '/clinical-days/day/fluid-balance': [],
  '/prescriptions/test': {id:'test',documentName:'Тестовий листок лікарських призначень',patientId:90001,status:'Saved'},
  '/prescriptions/test/items': [{id:'item',listId:'test',medicineName:'Тестова назва для перевірки переносу',
    medicineMethod:'—',regime:'—',status:'Active',sortOrder:1,
    dayParts:['morning','day','evening','night'].map(period => ({
      id:period,dayId:'1',dayDate:'2026-03-01',period,dose:null,isPlanned:false,isCompleted:false
    }))}],
  '/vital-signs/grid':[{id:'1',dayDate:'2026-03-01',entries:[]}]
};

async function run() {
  const browser = await chromium.launch();
  const failures = [];
  try {
    const page = await browser.newPage({serviceWorkers:'block'});
    page.setDefaultTimeout(12000);
    page.on('pageerror', e => failures.push(e.message));
    await page.route('**/*', route => {
      const url = new URL(route.request().url());
      if (url.pathname.startsWith('/api/')) {
        const data = fixtures[url.pathname.slice(4)];
        return route.fulfill({status:data ? 200 : 503, json:data ?? {message:'Тестова помилка'},
          headers:{'access-control-allow-origin':origin, 'access-control-allow-credentials':'true'}});
      }
      if (url.origin !== origin) return route.abort();
      const file = resolve(dist, url.pathname.includes('.') ? url.pathname.slice(1) : 'index.html');
      return file.startsWith(dist+sep) ? route.fulfill({path:file}) : route.abort();
    });
    await page.addInitScript(() => {
      if(location.pathname !== '/login') localStorage.setItem('auth:session','1');
      localStorage.setItem('themeMode', location.search.includes('dark') ? 'dark' : 'light');
    });
    for (const theme of ['light','dark']) {
      for (const path of ['login','select','icu/doctor','icu/nurse','icu/doctor/create-card','prescriptions/doctor',
        'prescriptions/nurse','prescriptions/antibiotics','admin','prosthetics','prosthetics/production','equipment-checks','shift-handover',
        'icu/doctor/episode/test','icu/nurse/episode/test','prescriptions/doctor/test','prescriptions/nurse/test']) {
        const role = path.includes('nurse') ? 'NURSE' : ['admin','equipment-checks'].includes(path) ? 'ADMINISTRATOR' : 'HEAD_OF_DEPARTMENT';
        fixtures['/users/me'] = {id:1,login:'synthetic',fullName:'Тестовий користувач',role};
        await page.setViewportSize({width:1366,height:800});
        await page.goto(origin+'/'+path+'?'+theme);
        const list = ['icu/doctor','icu/nurse','prescriptions/doctor','prescriptions/nurse','admin','prosthetics','prosthetics/production'].includes(path);
        await page.locator(list ? 'tbody tr' : path==='login' ? '#login' : path.includes('/episode/') ? '.document-header' : 'h1').first().waitFor();
        await page.evaluate(() => document.fonts.ready);
        await page.waitForTimeout(350);
        assert.equal(new URL(page.url()).pathname, '/'+path);
        if (path.startsWith('prescriptions/') && path.endsWith('/test')) {
          await page.getByText('Тестова назва для перевірки переносу').first().waitFor();
          await page.locator('.clinical-grid').first().waitFor();
        }
        const check = async label => {
          const overflow = await page.evaluate(() => document.documentElement.scrollWidth-innerWidth);
          if (overflow>1) failures.push([theme,path,label,overflow]);
          if (process.env.UI_SCREENSHOTS && [1366,360,'drawer','matrix','ppr','fullscreen'].includes(label)) {
            await page.screenshot({path:join(output,[theme,path.replaceAll('/','-'),label].join('-')+'.png')});
          }
        };
        for (const [width,height] of [[1920,1080],[1440,900],[1366,800],[1024,768],[768,1024],[390,844],[360,800],[320,800]]) {
          await page.setViewportSize({width,height});
          await page.waitForTimeout(240);
          await check(width);
        }
        if (path==='login') {
          const password = page.locator('#password');
          assert(await page.locator('#login').evaluate(el => el.validity.valueMissing));
          assert(await password.evaluate(el => el.validity.valueMissing));
          await page.getByRole('button',{name:'Показати пароль'}).click();
          await page.locator('#password[type="text"]').waitFor();
          await page.getByRole('button',{name:'Приховати пароль'}).click();
          await page.locator('#password[type="password"]').waitFor();
        }
        if (path==='icu/doctor/episode/test') {
          await page.getByRole('button',{name:'Розгорнути на весь екран'}).click();
          const grid = page.getByRole('dialog');
          await grid.waitFor();
          const status = grid.locator('header .text-warning');
          const contrast = await status.evaluate(el => {
            // Read the rendered text and tinted badge over the opaque header.
            const ctx = document.createElement('canvas').getContext('2d');
            function luminance(color) {
              ctx.fillStyle = color;
              ctx.fillRect(0,0,1,1);
              const [r,g,b] = Array.from(ctx.getImageData(0,0,1,1).data, n => {
                const v = n/255;
                return v <= 0.04045 ? v/12.92 : ((v+0.055)/1.055)**2.4;
              });
              return 0.2126*r + 0.7152*g + 0.0722*b;
            }
            luminance(getComputedStyle(el.closest('header')).backgroundColor);
            const bg = luminance(getComputedStyle(el).backgroundColor);
            const fg = luminance(getComputedStyle(el).color);
            return (Math.max(fg,bg)+0.05)/(Math.min(fg,bg)+0.05);
          });
          assert(contrast >= 4.5, `low contrast for clinical day status: ${contrast}`);
          const heading = grid.locator('thead th').first();
          assert(await heading.evaluate(el => el.clientWidth >= 140 && el.scrollWidth <= el.clientWidth+1), 'hourly heading overlaps hours');
          assert(await grid.locator('footer').evaluate(el => {
            const [status, actions] = [...el.children].map(child => child.getBoundingClientRect());
            return el.scrollWidth <= el.clientWidth+1 && (status.right <= actions.left || status.bottom <= actions.top);
          }), 'hourly status overlaps actions');
          await check('fullscreen');
          await grid.getByRole('button',{name:'Закрити вікно (Esc)',exact:true}).click();
          await grid.waitFor({state:'hidden'});
        }
        if (path==='admin') {
          await page.getByRole('tab',{name:'Доступи та ролі'}).click();
          await page.getByText('Перегляд інформації про пацієнта').waitFor();
          const operation = page.getByText('Перегляд інформації про пацієнта');
          const column = await operation.locator('..').boundingBox();
          assert(column && column.width < 180, 'sticky column covers roles');
          await check('matrix');
        }
        if (path==='icu/doctor') {
          await page.getByRole('button',{name:'Пацієнт',exact:true}).first().click();
          assert.match(await page.locator('tbody tr').first().innerText(), /Бондар/);
          await page.getByPlaceholder(/Пошук пацієнта/).fill('Коваль');
          assert.equal(await page.locator('tbody tr').count(),8);
        }
        if (path==='prescriptions/doctor') {
          await page.getByTestId('ppr-control-90001').click();
          await page.getByTestId('ppr-dialog').waitFor();
          await check('ppr');
          await page.keyboard.press('Escape');
          await page.getByTestId('ppr-dialog').waitFor({state:'hidden'});
          await page.getByRole('button',{name:'Відкрити',exact:true}).last().click();
          const empty = page.getByText('Немає листків призначень');
          await empty.waitFor();
          const rect = await empty.boundingBox();
          if (!rect || rect.y<0 || rect.y>800) failures.push(['drawer',rect]);
          await check('drawer');
        }
        console.log(theme,path,'ok');
      }
    }
    assert.deepEqual(failures,[]);
    console.log('All layout checks passed.');
  } catch (error) {
    console.error(error);
    process.exitCode = 1;
  } finally { await browser.close(); }
}
run().catch(error => {console.error(error);process.exitCode=1;});
