export function selectBase(bases) {
  const params = new URLSearchParams(location.search);
  const base = bases.includes(params.get('base')) ? params.get('base') : 'bureau/synthese';
  const project = document.getElementById('project');
  const template = document.getElementById('template');
  const [selected] = base.split('/');
  for (const name of new Set(bases.map(key => key.split('/')[0]))) {
    project.add(new Option(name, name));
  }
  project.value = selected;
  project.selectedOptions[0].defaultSelected = true;
  for (const key of bases.filter(key => key.startsWith(selected + '/'))) {
    template.add(new Option(key.split('/')[1], key));
  }
  template.value = base;
  template.selectedOptions[0].defaultSelected = true;
  project.onchange = () => location.search = '?base=' + bases.find(k => k.startsWith(project.value + '/'));
  template.onchange = () => location.search = '?base=' + template.value;
  document.getElementById('switch').href += '?base=' + base;
  return base;
}
