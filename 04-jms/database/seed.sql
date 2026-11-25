-- - Начальные данные для первого запуска.
INSERT INTO authors(id,name,country,birth_year) VALUES
  (1,'Антон Чехов','Россия',1860),
  (2,'Урсула Ле Гуин','США',1929);
INSERT INTO books(id,title,published_year,price,stock,author_id) VALUES
  (1,'Рассказы',1899,490.00,12,1),
  (2,'Волшебник Земноморья',1968,790.00,7,2),
  (3,'Левая рука тьмы',1969,850.00,4,2);
