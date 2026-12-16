const fs=require('fs');const h=fs.readFileSync('/tmp/dlpush/index.html','utf8');
const js=[...h.matchAll(/<script>([\s\S]*?)<\/script>/g)].map(m=>m[1]).join('\n');
const lines=js.split('\n');const decl={};
// top-level decls: line starts at col 0 with function/const/let
for(let i=0;i<lines.length;i++){const L=lines[i];let m=L.match(/^(?:async\s+)?function\s+([A-Za-z_$][\w$]*)/)||L.match(/^(?:const|let|var)\s+([A-Za-z_$][\w$]*)\s*=/);
 if(!m)continue;let j=i+1;while(j<lines.length&&!(/^\S/.test(lines[j])&&!/^[}\])]/.test(lines[j])))j++;
 // include closing line(s) starting with } ] )
 let src=lines.slice(i,j).join('\n');
 // multi-decl const a=..., b=... on one line: register all names
 const names=[m[1]];const mm=L.match(/^(?:const|let|var)\s+(.*)/);if(mm){for(const x of mm[1].matchAll(/(?:^|,\s*)([A-Za-z_$][\w$]*)\s*=/g))names.push(x[1]);}
 for(const n of names)if(!decl[n])decl[n]=src;}
const need=new Set(),order=[];const skip=new Set(['S','M','I','E','B','g','r','s','m','t','p','n','d','v','c','a','b','x','y','i','j','k','L','u','q','w','o']);
function visit(n){if(need.has(n)||!decl[n])return;need.add(n);const src=decl[n];for(const id of new Set(src.match(/[A-Za-z_$][\w$]*/g)))if(id!==n&&decl[id]&&!skip.has(id))visit(id);order.push(src);}
visit('parseTask');
const out='var S={projects:[],settings:{}};\n'+[...new Set(order)].join('\n')+'\n';
fs.writeFileSync('nlp.js',out);console.log([...need].join(' '),out.length);
